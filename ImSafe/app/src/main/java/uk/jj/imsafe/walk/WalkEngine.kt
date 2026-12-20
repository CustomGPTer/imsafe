// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.content.Context
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.Contact
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.SavedFix
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Geo
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.DeviceInfo
import java.util.UUID

/**
 * Everything that happens on a walk, in one place: start, extend, the "Are you OK?" check,
 * alerts, cancelling, the danger PIN and arrival. Every change is saved straight away,
 * so the walk carries on correctly if the app is closed or the phone restarts.
 *
 * The service and the alarms call [tick]; it works out what's due and does it once.
 */
object WalkEngine {
    /** Alert rounds that include phone calls; after these, texts only. */
    const val CALL_ROUNDS = 3
    /** How long a hidden (danger PIN) alert keeps sending locations. */
    const val DURESS_MINUTES = 30
    /** Alerts stop repeating after this long. */
    const val ALERT_MAX_HOURS = 12
    const val ARRIVE_METRES = 50.0
    const val FIRST_ALERT_WAIT_MS = 20_000L

    private val graph get() = ImSafeApp.graph

    /** Told whenever the walk changes, so the service can react straight away. */
    @Volatile var onChanged: (() -> Unit)? = null

    fun current(): Journey? = graph.journeys.current

    private fun recipients(): List<Contact> = graph.contacts.all.reachable()

    // ---------- Starting and finishing ----------

    fun start(context: Context, destination: Place?, minutes: Int, tellContacts: Boolean, startFix: Fix?, now: Long = System.currentTimeMillis()): Journey {
        current()?.let { graph.journeys.finish(it.id, EndReason.ENDED_BY_USER, now) }
        val saved = startFix?.toSaved()
        val j = Journey(
            id = UUID.randomUUID().toString(),
            startedAt = now,
            destination = destination,
            dueAt = now + minutes * 60_000L,
            toldContacts = tellContacts && recipients().isNotEmpty(),
            startFix = saved, lastFix = saved, anchorFix = saved, lastMovedAt = now,
        )
        graph.journeys.start(j)
        if (j.toldContacts) send(context, j, SmsKind.SET_OFF, graph.settings.value.wording.setOff, now)
        changed(context)
        return j
    }

    /** Adds time. From a check, this also stops the alarm. */
    fun extend(context: Context, minutes: Int, now: Long = System.currentTimeMillis(), fromNow: Boolean = false) {
        val j = current() ?: return
        if (j.phase != Phase.WALKING && j.phase != Phase.CHECKING) return
        if (j.kind != JourneyKind.WALK) return
        graph.journeys.edit(j.id) {
            it.copy(
                dueAt = (if (fromNow) now else maxOf(it.dueAt, now)) + minutes * 60_000L,
                phase = Phase.WALKING, reason = null, checkEndsAt = null,
                lastMovedAt = now, anchorFix = it.lastFix ?: it.anchorFix,
                offRouteStrikes = 0, offRouteQuietUntil = now + 10 * 60_000L,
            )
        }
        changed(context)
    }

    /** Arrived, or the user ended the walk with their PIN. */
    fun endSafely(context: Context, reason: EndReason, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase == Phase.ALERTING) {
            cancelAlert(context, now); return
        }
        if (j.phase == Phase.DURESS) return
        graph.journeys.finish(j.id, reason, now)
        if (j.toldContacts) send(context, j, SmsKind.HOME_SAFE, graph.settings.value.wording.homeSafe, now)
        changed(context)
    }

    // ---------- Lone working ----------

    /** Starts a lone-working shift: an "Are you OK?" check every [intervalMinutes] until it's ended. */
    fun startShift(context: Context, intervalMinutes: Int, startFix: Fix?, now: Long = System.currentTimeMillis()): Journey {
        current()?.let { graph.journeys.finish(it.id, EndReason.ENDED_BY_USER, now) }
        val minutes = intervalMinutes.coerceIn(5, 240)
        val saved = startFix?.toSaved()
        val j = Journey(
            id = UUID.randomUUID().toString(), startedAt = now, kind = JourneyKind.LONE_WORK,
            intervalMinutes = minutes, dueAt = now + minutes * 60_000L,
            startFix = saved, lastFix = saved, anchorFix = saved, lastMovedAt = now,
        )
        graph.journeys.start(j)
        changed(context)
        return j
    }

    /** Checks in on a lone-working shift: the next check is a full interval from now. */
    fun checkIn(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.kind != JourneyKind.LONE_WORK) return
        if (j.phase != Phase.WALKING && j.phase != Phase.CHECKING) return
        graph.journeys.edit(j.id) {
            it.copy(
                phase = Phase.WALKING, reason = null, checkEndsAt = null,
                dueAt = now + it.intervalMinutes.coerceAtLeast(5) * 60_000L,
                checkIns = it.checkIns + 1, lastMovedAt = now,
            )
        }
        changed(context)
    }

    // ---------- Checks and alerts ----------

    /** What a correct PIN at the check leads to. The danger PIN shows the same thing. */
    enum class CheckOutcome { CHOOSE, CHECKED_IN, CANCELLED }

    fun outcomeFor(j: Journey): CheckOutcome = when {
        j.kind == JourneyKind.ALERT_ONLY -> CheckOutcome.CANCELLED
        j.kind == JourneyKind.LONE_WORK -> CheckOutcome.CHECKED_IN
        j.reason == Reason.PANIC -> CheckOutcome.CANCELLED
        else -> CheckOutcome.CHOOSE
    }

    /**
     * Correct PIN at the "Are you OK?" check. The check stops straight away, so the alert can
     * never start while the user is choosing what to do next.
     */
    fun passCheck(context: Context, now: Long = System.currentTimeMillis()): CheckOutcome? {
        val j = current() ?: return null
        if (j.phase != Phase.CHECKING) return null
        val outcome = outcomeFor(j)
        when (outcome) {
            CheckOutcome.CANCELLED -> if (j.kind == JourneyKind.ALERT_ONLY) {
                graph.journeys.finish(j.id, EndReason.ENDED_BY_USER, now)
            } else {
                // A panic trigger during a walk or shift: carry on as before.
                graph.journeys.edit(j.id) {
                    it.copy(phase = Phase.WALKING, reason = null, checkEndsAt = null, dueAt = maxOf(it.dueAt, now + 5 * 60_000L))
                }
            }
            CheckOutcome.CHECKED_IN -> { checkIn(context, now); return outcome }
            CheckOutcome.CHOOSE -> graph.journeys.edit(j.id) {
                // Five minutes' grace while they choose; adding time starts from now.
                it.copy(
                    phase = Phase.WALKING, reason = null, checkEndsAt = null, dueAt = now + 5 * 60_000L,
                    lastMovedAt = now, anchorFix = it.lastFix ?: it.anchorFix,
                    offRouteStrikes = 0, offRouteQuietUntil = now + 10 * 60_000L,
                )
            }
        }
        changed(context)
        return outcome
    }

    /**
     * A panic trigger (shake, power or volume buttons, widget). A short "Are you OK?" first, so a
     * knock in a bag can be cancelled; set to none, the alert goes straight away.
     */
    fun panic(context: Context, now: Long = System.currentTimeMillis()) {
        val countdown = graph.settings.value.panicCountdown
        if (countdown <= 0) {
            startAlert(context, Reason.PANIC, now); return
        }
        var j = current()
        if (j == null) {
            j = alertOnly(now)
            graph.journeys.start(j)
        }
        if (j.phase != Phase.WALKING) return
        graph.journeys.edit(j.id) {
            if (it.phase != Phase.WALKING) it
            else it.copy(phase = Phase.CHECKING, reason = Reason.PANIC, checkEndsAt = now + countdown.coerceIn(3, 60) * 1000L)
        }
        changed(context)
        // From the background Android may refuse to start the service straight away; an alarm is
        // always allowed to, so give it a nudge in a moment.
        Alarms.kick(context)
    }

    private fun alertOnly(now: Long) = Journey(
        id = UUID.randomUUID().toString(), startedAt = now, kind = JourneyKind.ALERT_ONLY,
        dueAt = now, phase = Phase.WALKING, lastMovedAt = now,
    )

    fun startCheck(context: Context, reason: Reason, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase != Phase.WALKING) return
        val seconds = graph.settings.value.checkSeconds.coerceIn(15, 600)
        graph.journeys.edit(j.id) { it.copy(phase = Phase.CHECKING, reason = reason, checkEndsAt = now + seconds * 1000L) }
        changed(context)
    }

    /** Starts an alert straight away (the alert button, a missed check, or letting go in hold mode). */
    fun startAlert(context: Context, reason: Reason, now: Long = System.currentTimeMillis()) {
        var j = current()
        if (j == null) {
            // An alert from Home with no walk running: make a journey to carry it.
            j = alertOnly(now)
            graph.journeys.start(j)
        }
        if (j.phase == Phase.ALERTING || j.phase == Phase.DURESS) return
        graph.journeys.edit(j.id) {
            it.copy(phase = Phase.ALERTING, reason = reason, checkEndsAt = null, alertStartedAt = now, alertRound = 0, nextRoundAt = now)
        }
        changed(context)
        tick(context, now)
    }

    /** PIN entered during an alert: stand everyone down. */
    fun cancelAlert(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase != Phase.ALERTING) return
        graph.journeys.finish(j.id, EndReason.ALERT_CANCELLED, now)
        send(context, j, SmsKind.ALL_CLEAR, graph.settings.value.wording.allClear, now)
        changed(context)
    }

    /**
     * The danger PIN: the screen looks cancelled, but contacts get a hidden alert
     * and location updates for [DURESS_MINUTES], with no calls and no sound.
     */
    fun duress(context: Context, now: Long = System.currentTimeMillis()) {
        var j = current()
        if (j == null) {
            j = alertOnly(now)
            graph.journeys.start(j)
        }
        if (j.phase == Phase.DURESS) return
        val repeat = graph.settings.value.repeatMinutes.coerceIn(2, 30)
        val updated = graph.journeys.edit(j.id) {
            it.copy(
                phase = Phase.DURESS, checkEndsAt = null, duressDuring = it.phase,
                alertStartedAt = it.alertStartedAt ?: now,
                duressUntil = now + DURESS_MINUTES * 60_000L,
                nextRoundAt = now + repeat * 60_000L,
            )
        } ?: return
        send(context, updated, SmsKind.DURESS, graph.settings.value.wording.duress, now)
        changed(context)
    }

    // ---------- The clock ----------

    /** Does whatever is due. Safe to call as often as you like. Returns when it next needs calling. */
    fun tick(context: Context, now: Long = System.currentTimeMillis()): Long? {
        val j = current() ?: return null
        when (j.phase) {
            Phase.WALKING -> if (now >= j.dueAt && j.kind != JourneyKind.ALERT_ONLY) {
                startCheck(context, if (j.kind == JourneyKind.LONE_WORK) Reason.CHECK_IN else Reason.TIME_UP, now)
            }
            Phase.CHECKING -> if (now >= (j.checkEndsAt ?: now)) startAlert(context, j.reason ?: Reason.TIME_UP, now)
            Phase.ALERTING -> {
                val started = j.alertStartedAt ?: now
                if (now - started > ALERT_MAX_HOURS * 3_600_000L) {
                    graph.journeys.edit(j.id) { it.copy(nextRoundAt = null) }
                } else if (j.nextRoundAt != null && now >= j.nextRoundAt) {
                    runRound(context, j, now)
                }
            }
            Phase.DURESS -> {
                if (now >= (j.duressUntil ?: now)) {
                    graph.journeys.finish(j.id, EndReason.DURESS, now)
                    changed(context)
                } else if (j.nextRoundAt != null && now >= j.nextRoundAt) {
                    val repeat = graph.settings.value.repeatMinutes.coerceIn(2, 30)
                    var won = false
                    val claimed = graph.journeys.edit(j.id) {
                        if (it.phase != Phase.DURESS || it.nextRoundAt != j.nextRoundAt) it
                        else it.copy(nextRoundAt = now + repeat * 60_000L).also { won = true }
                    }
                    if (won && claimed != null) send(context, claimed, SmsKind.UPDATE, graph.settings.value.wording.update, now)
                }
            }
            Phase.ENDED -> Unit
        }
        return nextEventAt()
    }

    fun nextEventAt(): Long? {
        val j = current() ?: return null
        return when (j.phase) {
            Phase.WALKING -> if (j.kind == JourneyKind.ALERT_ONLY) null else j.dueAt
            Phase.CHECKING -> j.checkEndsAt
            Phase.ALERTING -> j.nextRoundAt
            Phase.DURESS -> listOfNotNull(j.nextRoundAt, j.duressUntil).minOrNull()
            Phase.ENDED -> null
        }
    }

    private fun runRound(context: Context, j: Journey, now: Long) {
        val repeat = graph.settings.value.repeatMinutes.coerceIn(2, 30)
        val round = j.alertRound
        // The first alert waits up to 20 seconds for a location, so it can say where you are.
        val fresh = j.lastFix?.let { now - it.time < 2 * 60_000L } == true
        if (round == 0 && !fresh && now - (j.alertStartedAt ?: now) < FIRST_ALERT_WAIT_MS) return
        // Claim the round first so it can never be sent twice, even if two ticks race.
        var won = false
        val claimed = graph.journeys.edit(j.id) {
            if (it.phase != Phase.ALERTING || it.alertRound != round || it.nextRoundAt != j.nextRoundAt) it
            else it.copy(alertRound = round + 1, nextRoundAt = now + repeat * 60_000L).also { won = true }
        } ?: return
        if (!won) return
        val wording = graph.settings.value.wording
        if (round == 0) send(context, claimed, SmsKind.ALERT, wording.alert, now)
        else send(context, claimed, SmsKind.UPDATE, wording.update, now)
        onChanged?.invoke()
    }

    // ---------- Location ----------

    fun onFix(context: Context, fix: Fix, battery: Int?, now: Long = System.currentTimeMillis()) {
        val s = graph.settings.value
        val acc = fix.accuracyMetres?.toDouble() ?: 50.0
        val goodFix = acc <= 100.0
        val saved = fix.toSaved()
        // Only the location fields change here, applied to the latest saved walk, so a check or
        // alert that started a moment ago is never undone.
        val next = graph.journeys.current?.let { cur ->
            graph.journeys.edit(cur.id) { it0 ->
                val anchor = it0.anchorFix
                val moved = anchor == null ||
                    Geo.distance(anchor.latitude, anchor.longitude, fix.latitude, fix.longitude) > maxOf(30.0, acc)
                var strikes = it0.offRouteStrikes
                val d = it0.destination
                val st = it0.startFix
                if (it0.phase == Phase.WALKING && s.offRouteCheck && d != null && st != null && goodFix && now >= it0.offRouteQuietUntil) {
                    val off = Geo.distanceFromPath(st.latitude, st.longitude, d.latitude, d.longitude, fix.latitude, fix.longitude)
                    strikes = if (off > s.offRouteMetres + acc) strikes + 1 else 0
                }
                it0.copy(
                    lastFix = saved,
                    startFix = it0.startFix ?: saved,
                    anchorFix = if (moved) saved else anchor,
                    lastMovedAt = if (moved) now else it0.lastMovedAt,
                    offRouteStrikes = strikes,
                )
            }
        } ?: return
        val j = next
        val dest = j.destination

        if (j.phase == Phase.WALKING && j.kind == JourneyKind.WALK) {
            if (dest != null && goodFix &&
                Geo.distance(dest.latitude, dest.longitude, fix.latitude, fix.longitude) <= ARRIVE_METRES + minOf(acc, 50.0)
            ) {
                endSafely(context, EndReason.ARRIVED, now)
                WalkNotifications.arrived(context)
                return
            }
            if (j.offRouteStrikes >= 2) {
                graph.journeys.edit(j.id) { it.copy(offRouteStrikes = 0, offRouteQuietUntil = now + 10 * 60_000L) }
                startCheck(context, Reason.OFF_ROUTE, now)
                return
            }
            if (s.stoppedCheck && now - j.lastMovedAt >= s.stoppedMinutes * 60_000L) {
                startCheck(context, Reason.STOPPED, now)
                return
            }
        }
        if (s.batterySend && battery != null && battery <= 10 && !j.batterySent &&
            (j.phase == Phase.WALKING || j.phase == Phase.CHECKING) && j.kind == JourneyKind.WALK
        ) {
            var won = false
            val b = graph.journeys.edit(j.id) { if (it.batterySent) it else it.copy(batterySent = true).also { won = true } }
            if (won && b != null) send(context, b, SmsKind.BATTERY, s.wording.battery, now, battery)
        }
    }

    /** Last chance before the phone switches off: send where we are. */
    fun onShutdown(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase == Phase.ENDED || j.phase == Phase.DURESS) return
        send(context, j, SmsKind.UPDATE, SHUTDOWN_TEXT, now)
    }

    const val SHUTDOWN_TEXT = "ImSafe: {name}'s phone is switching off while ImSafe is watching over them. {location}"

    // ---------- Sending ----------

    private fun send(context: Context, j: Journey, kind: SmsKind, template: String, now: Long, battery: Int? = null) {
        val s = graph.settings.value
        val fix = j.lastFix
        val bat = battery ?: DeviceInfo.batteryPercent(context)
        for (c in recipients()) {
            val body = Templates.render(
                template,
                MessageValues(
                    name = s.userName, contactFirstName = c.firstName, time = now,
                    latitude = fix?.latitude, longitude = fix?.longitude, accuracyMetres = fix?.accuracyMetres,
                    fixAgeMillis = fix?.let { now - it.time }, battery = bat,
                    due = j.dueAt, destination = j.destination?.name,
                    reason = j.reason?.let { Templates.reasonText(it) },
                ),
            )
            SmsSender.queue(context, SmsSender.newMessage(c.number, c.name, c.id, body, kind, "walk-" + j.id, now))
        }
    }

    private fun changed(context: Context) {
        Alarms.schedule(context, nextEventAt())
        onChanged?.invoke()
        JourneyService.sync(context)
    }

    /**
     * The next alert round whose calls haven't started, claimed so it only runs once.
     * Null when there's nothing to ring.
     */
    fun claimCallRound(): Int? {
        val j = current() ?: return null
        if (j.phase != Phase.ALERTING || !graph.settings.value.callDuringAlert) return null
        val round = j.callRoundsStarted
        if (round >= j.alertRound || round >= CALL_ROUNDS) return null
        var won = false
        graph.journeys.edit(j.id) {
            if (it.phase != Phase.ALERTING || it.callRoundsStarted != round) it
            else it.copy(callRoundsStarted = round + 1).also { won = true }
        } ?: return null
        return if (won) round else null
    }

    fun isAlerting(id: String) = current()?.let { it.id == id && it.phase == Phase.ALERTING } == true

    fun alertContacts(): List<Contact> = recipients()

    fun Fix.toSaved() = SavedFix(latitude, longitude, accuracyMetres, time)
}
