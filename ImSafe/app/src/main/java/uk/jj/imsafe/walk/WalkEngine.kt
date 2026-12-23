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
import uk.jj.imsafe.data.Wording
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
 * What the user sees is [current]. A danger-PIN alert runs separately in [hidden], so nothing
 * done on screen afterwards can stop it.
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
    /** A location less certain than this can't end a walk by itself. */
    const val ARRIVE_ACCURACY_METRES = 40.0
    /** Fixes in a row needed at the destination, and the least time between them. */
    const val ARRIVE_FIXES = 2
    const val ARRIVE_GAP_MS = 3_000L
    /** Older than this, a location says where someone was, not where they are. */
    const val RECENT_FIX_MS = 60_000L
    const val FIRST_ALERT_WAIT_MS = 20_000L
    const val HOLD_SECONDS = 10
    const val GRACE_MS = 5 * 60_000L

    private val graph get() = ImSafeApp.graph

    /** Told whenever the walk changes, so the service can react straight away. */
    @Volatile var onChanged: (() -> Unit)? = null

    fun current(): Journey? = graph.journeys.current

    /** A danger-PIN alert that's quietly running, if there is one. */
    fun hidden(): Journey? = graph.journeys.hidden

    private fun recipients(): List<Contact> = graph.contacts.all.reachable()

    private fun practising(now: Long) = graph.settings.value.testMode(now)

    /** Something is running that needs the service. An alert past its time limit doesn't. */
    fun serviceNeeded(): Boolean = hidden() != null || current()?.let { it.phase != Phase.ENDED && it.alertExpiredAt == null } == true

    // ---------- Starting and finishing ----------

    /**
     * Starts a walk. A walk, shift or alert that's already running is never replaced:
     * it has to be ended with the PIN first, so that one is returned unchanged.
     */
    fun start(context: Context, destination: Place?, minutes: Int, tellContacts: Boolean, startFix: Fix?, now: Long = System.currentTimeMillis()): Journey {
        endOldPractice(context, now)
        current()?.let { return it }
        val saved = startFix?.toSaved()
        val told = tellContacts && recipients().isNotEmpty()
        val j = Journey(
            id = UUID.randomUUID().toString(),
            startedAt = now,
            destination = destination,
            dueAt = now + minutes * 60_000L,
            toldContacts = told,
            startFix = saved, lastFix = saved, anchorFix = saved, lastMovedAt = now,
            test = practising(now), owesLocation = told && saved == null,
        )
        if (!graph.journeys.start(j)) return current() ?: j
        if (j.toldContacts) send(context, j, SmsKind.SET_OFF, graph.settings.value.wording.setOff, now)
        changed(context, now)
        return j
    }

    /** Adds time to a walk. A check or an alert has to be answered with the PIN first. */
    fun extend(context: Context, minutes: Int, now: Long = System.currentTimeMillis(), journeyId: String? = null) {
        val j = current() ?: return
        if (journeyId != null && journeyId != j.id) return
        if (j.phase != Phase.WALKING || j.kind != JourneyKind.WALK) return
        graph.journeys.edit(j.id) {
            if (it.phase != Phase.WALKING) it
            else it.copy(
                // After a check for running out of time, added time counts from now. Otherwise it
                // goes on top of the time that's left.
                dueAt = (if (it.graceOnly) now else maxOf(it.dueAt, now)) + minutes * 60_000L,
                graceOnly = false,
                lastMovedAt = now, anchorFix = it.lastFix ?: it.anchorFix,
                offRouteStrikes = 0, offRouteQuietUntil = now + 10 * 60_000L,
            )
        }
        changed(context, now)
    }

    /** When the walk would be due if [minutes] were added now. */
    fun dueIfExtended(j: Journey, minutes: Int, now: Long = System.currentTimeMillis()): Long =
        (if (j.graceOnly) now else maxOf(j.dueAt, now)) + minutes * 60_000L

    /** Arrived, or the user ended the walk with their PIN. */
    fun endSafely(context: Context, reason: EndReason, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase == Phase.ALERTING) {
            cancelAlert(context, now); return
        }
        graph.journeys.finish(j.id, reason, now) ?: return
        supersedeAll(j)
        // After the danger PIN, contacts must never be told that all is well.
        if (j.toldContacts && !j.decoy) send(context, j, SmsKind.HOME_SAFE, graph.settings.value.wording.homeSafe, now)
        changed(context, now)
    }

    /**
     * A practice belongs to the test mode it was started in. When that ends, the practice ends
     * too: it never turns into a real alert, and never quietly stays a practice either.
     */
    private fun endOldPractice(context: Context, now: Long) {
        val h = hidden()
        if (h != null && h.test && !practising(now)) graph.journeys.finishHidden(h.id, now)
        val j = current() ?: return
        if (!j.test || practising(now)) return
        graph.journeys.finish(j.id, EndReason.PRACTICE_OVER, now) ?: return
        WalkNotifications.practiceOver(context)
        changed(context, now)
    }

    // ---------- Lone working ----------

    /**
     * Starts a lone-working shift: an "Are you OK?" check every [intervalMinutes] until it's ended.
     * Like [start], it never replaces something that's already running.
     */
    fun startShift(context: Context, intervalMinutes: Int, startFix: Fix?, now: Long = System.currentTimeMillis()): Journey {
        endOldPractice(context, now)
        current()?.let { return it }
        val minutes = intervalMinutes.coerceIn(5, 240)
        val saved = startFix?.toSaved()
        val j = Journey(
            id = UUID.randomUUID().toString(), startedAt = now, kind = JourneyKind.LONE_WORK,
            intervalMinutes = minutes, dueAt = now + minutes * 60_000L,
            startFix = saved, lastFix = saved, anchorFix = saved, lastMovedAt = now,
            test = practising(now),
        )
        if (!graph.journeys.start(j)) return current() ?: j
        changed(context, now)
        return j
    }

    /**
     * Checks in early on a lone-working shift: the next check is a full interval from now.
     * Once "Are you OK?" is showing, only the PIN answers it.
     */
    fun checkIn(context: Context, now: Long = System.currentTimeMillis(), journeyId: String? = null) {
        val j = current() ?: return
        if (journeyId != null && journeyId != j.id) return
        if (j.kind != JourneyKind.LONE_WORK || j.phase != Phase.WALKING) return
        graph.journeys.edit(j.id) { if (it.phase == Phase.WALKING) it.checkedIn(now) else it }
        changed(context, now)
    }

    private fun Journey.checkedIn(now: Long) = copy(
        phase = Phase.WALKING, reason = null, checkEndsAt = null,
        dueAt = now + intervalMinutes.coerceAtLeast(5) * 60_000L,
        checkIns = checkIns + 1, lastMovedAt = now,
    )

    // ---------- Hold mode ----------

    fun setHoldMode(context: Context, on: Boolean, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.kind != JourneyKind.WALK) return
        graph.journeys.edit(j.id) { it.copy(holdMode = on, holdEndsAt = null) }
        changed(context, now)
    }

    /** The thumb has left the screen. The countdown is saved with the walk, so nothing on screen can lose it. */
    fun holdReleased(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (!j.holdMode || j.phase != Phase.WALKING || j.holdEndsAt != null) return
        graph.journeys.edit(j.id) {
            if (!it.holdMode || it.phase != Phase.WALKING || it.holdEndsAt != null) it
            else it.copy(holdEndsAt = now + HOLD_SECONDS * 1000L)
        }
        changed(context, now)
    }

    /** The right PIN after letting go: back to holding, or out of hold mode. */
    fun holdAnswered(context: Context, leave: Boolean, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        graph.journeys.edit(j.id) { it.copy(holdEndsAt = null, holdMode = it.holdMode && !leave) }
        changed(context, now)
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
        if (j.kind == JourneyKind.ALERT_ONLY) graph.journeys.finish(j.id, EndReason.ENDED_BY_USER, now)
        else graph.journeys.edit(j.id) { afterCheck(it, outcome, now) }
        changed(context, now)
        return outcome
    }

    private fun afterCheck(it: Journey, outcome: CheckOutcome, now: Long): Journey = when (outcome) {
        // A panic trigger during a walk or shift: carry on as before.
        CheckOutcome.CANCELLED -> it.copy(phase = Phase.WALKING, reason = null, checkEndsAt = null, dueAt = maxOf(it.dueAt, now + GRACE_MS))
        CheckOutcome.CHECKED_IN -> it.checkedIn(now)
        // An early check never takes time off the walk. If time had run out, there's five
        // minutes' grace while they choose, and time they add starts from now.
        CheckOutcome.CHOOSE -> it.copy(
            phase = Phase.WALKING, reason = null, checkEndsAt = null,
            graceOnly = it.dueAt <= now, dueAt = maxOf(it.dueAt, now + GRACE_MS),
            lastMovedAt = now, anchorFix = it.lastFix ?: it.anchorFix,
            offRouteStrikes = 0, offRouteQuietUntil = now + 10 * 60_000L,
        )
    }

    /**
     * A panic trigger (shake, power button, widget). A short "Are you OK?" first, so a
     * knock in a bag can be cancelled; set to none, the alert goes straight away.
     */
    fun panic(context: Context, now: Long = System.currentTimeMillis()) {
        endOldPractice(context, now)
        val countdown = graph.settings.value.panicCountdown
        var j = current()
        if (countdown <= 0 || j?.alertExpiredAt != null) {
            startAlert(context, Reason.PANIC, now); return
        }
        if (j == null) {
            j = alertOnly(now)
            if (!graph.journeys.start(j)) j = current() ?: return
        }
        val ends = now + countdown.coerceIn(3, 60) * 1000L
        graph.journeys.edit(j.id) {
            when (it.phase) {
                Phase.WALKING -> it.copy(phase = Phase.CHECKING, reason = Reason.PANIC, checkEndsAt = ends, holdEndsAt = null)
                // Already asking: keep whichever ends first, and go quiet like any other panic.
                Phase.CHECKING -> it.copy(reason = Reason.PANIC, checkEndsAt = minOf(it.checkEndsAt ?: ends, ends))
                else -> it
            }
        }
        changed(context, now)
        // From the background Android may refuse to start the service straight away; an alarm is
        // always allowed to, so give it a nudge in a moment.
        Alarms.kick(context)
    }

    private fun alertOnly(now: Long) = Journey(
        id = UUID.randomUUID().toString(), startedAt = now, kind = JourneyKind.ALERT_ONLY,
        dueAt = now, phase = Phase.WALKING, lastMovedAt = now, test = practising(now),
    )

    fun startCheck(context: Context, reason: Reason, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase != Phase.WALKING) return
        val seconds = graph.settings.value.checkSeconds.coerceIn(15, 600)
        graph.journeys.edit(j.id) {
            if (it.phase != Phase.WALKING) it
            else it.copy(phase = Phase.CHECKING, reason = reason, checkEndsAt = now + seconds * 1000L, holdEndsAt = null)
        }
        changed(context, now)
    }

    /** Starts an alert straight away (the alert button, a missed check, or letting go in hold mode). */
    fun startAlert(context: Context, reason: Reason, now: Long = System.currentTimeMillis()) {
        endOldPractice(context, now)
        var j = current()
        if (j == null) {
            // An alert from Home with no walk running: make a journey to carry it.
            j = alertOnly(now)
            if (!graph.journeys.start(j)) j = current() ?: return
        }
        // An alert that has reached its time limit can be started again; one that's running carries on.
        if (j.phase == Phase.ALERTING && j.alertExpiredAt == null) return
        graph.journeys.edit(j.id) {
            it.copy(
                phase = Phase.ALERTING, reason = reason, checkEndsAt = null, holdMode = false, holdEndsAt = null,
                alertStartedAt = now, alertRound = 0, callRoundsStarted = 0, nextRoundAt = now, alertExpiredAt = null,
                calledContacts = emptySet(), callFailures = 0,
            )
        }
        changed(context, now)
        tick(context, now)
    }

    /** PIN entered during an alert: stand everyone down. */
    fun cancelAlert(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase != Phase.ALERTING) return
        // Only the people who may have seen or heard the alert need to know it's off.
        val told = AlertStatus.reached(j, graph.outbox.all)
        graph.journeys.finish(j.id, EndReason.ALERT_CANCELLED, now) ?: return
        supersedeAll(j)
        if (!j.decoy) send(context, j, SmsKind.ALL_CLEAR, graph.settings.value.wording.allClear, now, only = told)
        changed(context, now)
    }

    /** Nothing about [j] that hasn't gone yet is true any more. A hidden alert's texts still go. */
    private fun supersedeAll(j: Journey) = graph.outbox.supersede(
        shareId(j), setOf(SmsKind.SET_OFF, SmsKind.ALERT, SmsKind.UPDATE, SmsKind.BATTERY, SmsKind.LOCATION_FOLLOW_UP),
    )

    /**
     * The danger PIN: the screen does exactly what the right PIN would have done, but contacts get
     * a hidden alert and location updates for [DURESS_MINUTES], with no calls and no sound.
     *
     * [ending] is true where the right PIN ends the walk. At a check it's worked out here, and the
     * walk or shift carries on showing if that's what the right PIN would have led to.
     */
    fun duress(context: Context, now: Long = System.currentTimeMillis(), ending: Boolean = true): CheckOutcome? {
        val j = current()
        val outcome = if (j?.phase == Phase.CHECKING) outcomeFor(j) else null
        val carriesOn = j != null && when {
            j.phase == Phase.CHECKING -> j.kind != JourneyKind.ALERT_ONLY
            j.phase == Phase.WALKING -> !ending
            else -> false
        }
        val base = j ?: alertOnly(now)
        val repeat = repeatMs()
        val secret = base.copy(
            // While the walk still shows, the hidden alert needs an identity of its own.
            id = if (carriesOn) UUID.randomUUID().toString() else base.id,
            shadow = carriesOn,
            phase = Phase.DURESS, checkEndsAt = null, holdMode = false, holdEndsAt = null, duressDuring = base.phase,
            alertStartedAt = base.alertStartedAt ?: now, alertExpiredAt = null, decoy = false,
            duressUntil = now + DURESS_MINUTES * 60_000L, nextRoundAt = now + repeat,
        )
        graph.journeys.hide(secret, carriesOn) {
            (if (outcome != null) afterCheck(it, outcome, now) else it.copy(holdEndsAt = null)).copy(decoy = true)
        }
        send(context, secret, SmsKind.DURESS, graph.settings.value.wording.duress, now)
        changed(context, now)
        return outcome
    }

    // ---------- The clock ----------

    private fun repeatMs() = graph.settings.value.repeatMinutes.coerceIn(2, 30) * 60_000L

    /** Does whatever is due. Safe to call as often as you like. Returns when it next needs calling. */
    fun tick(context: Context, now: Long = System.currentTimeMillis()): Long? {
        endOldPractice(context, now)
        tickHidden(context, now)
        val j = current() ?: return nextEventAt(now)
        when (j.phase) {
            Phase.WALKING -> when {
                j.holdEndsAt != null && now >= j.holdEndsAt -> startAlert(context, Reason.HOLD_RELEASED, now)
                j.kind == JourneyKind.ALERT_ONLY -> Unit
                now >= j.dueAt -> startCheck(context, if (j.kind == JourneyKind.LONE_WORK) Reason.CHECK_IN else Reason.TIME_UP, now)
                else -> checkStillness(context, j, now)
            }
            Phase.CHECKING -> if (now >= (j.checkEndsAt ?: now)) startAlert(context, j.reason ?: Reason.TIME_UP, now)
            Phase.ALERTING -> if (j.alertExpiredAt == null) {
                val started = j.alertStartedAt ?: now
                if (now - started > ALERT_MAX_HOURS * 3_600_000L) {
                    graph.journeys.edit(j.id) { it.copy(nextRoundAt = null, alertExpiredAt = now) }
                    WalkNotifications.alertExpired(context)
                    changed(context, now)
                } else if (j.nextRoundAt != null && now >= j.nextRoundAt) {
                    runRound(context, j, now)
                }
            }
            Phase.DURESS, Phase.ENDED -> Unit
        }
        return nextEventAt(now)
    }

    private fun tickHidden(context: Context, now: Long) {
        val h = hidden() ?: return
        if (now >= (h.duressUntil ?: now)) {
            graph.journeys.finishHidden(h.id, now)
            changed(context, now)
        } else if (h.nextRoundAt != null && now >= h.nextRoundAt) {
            var won = false
            val claimed = graph.journeys.editHidden(h.id) {
                if (it.nextRoundAt != h.nextRoundAt) it else it.copy(nextRoundAt = now + repeatMs()).also { won = true }
            }
            if (won && claimed != null) send(context, claimed, SmsKind.UPDATE, graph.settings.value.wording.update, now)
        }
    }

    /**
     * "Stopped moving" can't wait for the next location, because it may never come. Being still is
     * only certain while locations are arriving; if they've stopped, that's a different question.
     */
    private fun checkStillness(context: Context, j: Journey, now: Long) {
        val s = graph.settings.value
        if (!s.stoppedCheck || j.kind != JourneyKind.WALK) return
        val limit = s.stoppedMinutes * 60_000L
        val seen = j.lastFix?.time ?: return
        when {
            now - seen < 2 * 60_000L -> if (now - j.lastMovedAt >= limit) startCheck(context, Reason.STOPPED, now)
            now - maxOf(seen, j.lastMovedAt) >= limit && !j.lostLocationAsked -> {
                graph.journeys.edit(j.id) { it.copy(lostLocationAsked = true) }
                startCheck(context, Reason.LOST_LOCATION, now)
            }
        }
    }

    fun nextEventAt(now: Long = System.currentTimeMillis()): Long? {
        val h = hidden()
        val j = current()
        val own = if (j == null) emptyList() else when (j.phase) {
            Phase.WALKING -> if (j.kind == JourneyKind.ALERT_ONLY) emptyList() else listOf(j.dueAt, j.holdEndsAt)
            Phase.CHECKING -> listOf(j.checkEndsAt)
            Phase.ALERTING -> when {
                j.alertExpiredAt != null -> emptyList()
                // Still waiting for a location to put in the first text: it goes at the end of the wait.
                j.alertRound == 0 && !freshFix(j, now) -> listOf((j.alertStartedAt ?: now) + FIRST_ALERT_WAIT_MS)
                else -> listOf(j.nextRoundAt)
            }
            Phase.DURESS, Phase.ENDED -> emptyList()
        } + if (j.test && j.phase != Phase.ENDED) listOf(graph.settings.value.testModeUntil) else emptyList()
        return (own + listOf(h?.nextRoundAt, h?.duressUntil)).filterNotNull().minOrNull()
    }

    private fun freshFix(j: Journey, now: Long) = j.lastFix?.let { now - it.time < 2 * 60_000L } == true

    private fun runRound(context: Context, j: Journey, now: Long) {
        val round = j.alertRound
        // The first alert waits up to 20 seconds for a location, so it can say where you are.
        if (round == 0 && !freshFix(j, now) && now - (j.alertStartedAt ?: now) < FIRST_ALERT_WAIT_MS) return
        // Claim the round first so it can never be sent twice, even if two ticks race.
        var won = false
        val claimed = graph.journeys.edit(j.id) {
            if (it.phase != Phase.ALERTING || it.alertRound != round || it.nextRoundAt != j.nextRoundAt) it
            else it.copy(alertRound = round + 1, nextRoundAt = now + repeatMs()).also { won = true }
        } ?: return
        if (!won) return
        val wording = graph.settings.value.wording
        if (round == 0) send(context, claimed, SmsKind.ALERT, wording.alert, now)
        else send(context, claimed, SmsKind.UPDATE, wording.update, now)
        onChanged?.invoke()
    }

    // ---------- Location and battery ----------

    fun onFix(context: Context, fix: Fix, battery: Int?, now: Long = System.currentTimeMillis()) {
        val s = graph.settings.value
        val acc = fix.accuracyMetres?.toDouble() ?: 1_000.0
        val goodFix = acc <= 100.0
        // An old position is still worth telling contacts about if it's the newest there is, but it
        // never counts as arriving, moving or going off the route.
        val recent = now - fix.time <= RECENT_FIX_MS
        val saved = fix.toSaved()
        graph.journeys.hidden?.let { h ->
            graph.journeys.editHidden(h.id) { if (newer(it.lastFix, saved, now)) it.copy(lastFix = saved) else it }
        }
        // Only the location fields change here, applied to the latest saved walk, so a check or
        // alert that started a moment ago is never undone.
        var used = false
        val j = graph.journeys.current?.let { cur ->
            graph.journeys.edit(cur.id) { it0 ->
                used = newer(it0.lastFix, saved, now)
                if (!used) return@edit it0
                if (!recent) return@edit it0.copy(lastFix = saved)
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
                val there = it0.phase == Phase.WALKING && it0.kind == JourneyKind.WALK && d != null &&
                    acc <= ARRIVE_ACCURACY_METRES && fix.time >= it0.startedAt &&
                    Geo.distance(d.latitude, d.longitude, fix.latitude, fix.longitude) <= ARRIVE_METRES
                val counts = there && fix.time - it0.arriveFixAt >= ARRIVE_GAP_MS
                it0.copy(
                    lastFix = saved,
                    startFix = it0.startFix ?: saved,
                    anchorFix = if (moved) saved else anchor,
                    lastMovedAt = if (moved) now else it0.lastMovedAt,
                    offRouteStrikes = strikes,
                    arriveFixes = if (!there) 0 else if (counts) it0.arriveFixes + 1 else it0.arriveFixes,
                    arriveFixAt = if (counts) fix.time else it0.arriveFixAt,
                    lostLocationAsked = false,
                )
            }
        }
        if (j == null || !used) return

        if (recent && j.phase == Phase.WALKING && j.kind == JourneyKind.WALK) {
            if (j.arriveFixes >= ARRIVE_FIXES) {
                endSafely(context, EndReason.ARRIVED, now)
                WalkNotifications.arrived(context)
                return
            }
            if (j.owesLocation) {
                var won = false
                val b = graph.journeys.edit(j.id) { if (!it.owesLocation) it else it.copy(owesLocation = false).also { won = true } }
                if (won && b != null) send(context, b, SmsKind.LOCATION_FOLLOW_UP, Templates.LOCATION_FOLLOW_UP, now, messageTime = b.startedAt)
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
        onBattery(context, battery, now)
        // The first alert text may only be waiting for this.
        if (j.phase == Phase.ALERTING && j.alertRound == 0) tick(context, now)
    }

    private fun newer(old: SavedFix?, new: SavedFix, now: Long): Boolean =
        // A saved time in the future means the phone's clock was put back, so it proves nothing.
        old == null || old.time > now + 5_000 || new.time > old.time

    /** Sends the "battery is nearly flat" text once per walk, whether or not locations are arriving. */
    fun onBattery(context: Context, percent: Int?, now: Long = System.currentTimeMillis()) {
        val s = graph.settings.value
        if (!s.batterySend || percent == null || percent > 10) return
        val j = current() ?: return
        if (j.batterySent || j.kind != JourneyKind.WALK || (j.phase != Phase.WALKING && j.phase != Phase.CHECKING)) return
        var won = false
        val b = graph.journeys.edit(j.id) { if (it.batterySent) it else it.copy(batterySent = true).also { won = true } }
        if (won && b != null) send(context, b, SmsKind.BATTERY, s.wording.battery, now, percent)
    }

    /** Last chance before the phone switches off: send where we are. */
    fun onShutdown(context: Context, now: Long = System.currentTimeMillis()) {
        val j = current() ?: return
        if (j.phase == Phase.ENDED || j.alertExpiredAt != null) return
        send(context, j, SmsKind.UPDATE, SHUTDOWN_TEXT, now)
    }

    const val SHUTDOWN_TEXT = "ImSafe: {name}'s phone is switching off while ImSafe is watching over them. {location}"

    // ---------- Sending ----------

    fun shareId(j: Journey) = "walk-" + j.id

    private fun send(
        context: Context, j: Journey, kind: SmsKind, template: String, now: Long, battery: Int? = null,
        only: Set<String>? = null, messageTime: Long = now,
    ) {
        val s = graph.settings.value
        val fix = j.lastFix
        val bat = battery ?: DeviceInfo.batteryPercent(context)
        for (c in recipients()) {
            if (only != null && c.id !in only) continue
            val body = Templates.render(
                Wording.safe(kind, template),
                MessageValues(
                    name = s.userName, contactFirstName = c.firstName, time = messageTime,
                    latitude = fix?.latitude, longitude = fix?.longitude, accuracyMetres = fix?.accuracyMetres,
                    fixAgeMillis = fix?.let { now - it.time }, battery = bat,
                    due = j.dueAt, destination = j.destination?.name,
                    reason = j.reason?.let { Templates.reasonText(it) },
                ),
            )
            SmsSender.queue(context, SmsSender.newMessage(c.number, c.name, c.id, body, kind, shareId(j), now), practice = j.test)
        }
    }

    private fun changed(context: Context, now: Long = System.currentTimeMillis()) {
        Alarms.schedule(context, nextEventAt(now))
        onChanged?.invoke()
        JourneyService.sync(context)
    }

    /**
     * The next alert round whose calls haven't started, claimed so it only runs once.
     * Null when there's nothing to ring.
     */
    fun claimCallRound(): Int? {
        val j = current() ?: return null
        if (j.phase != Phase.ALERTING || j.alertExpiredAt != null || !graph.settings.value.callDuringAlert) return null
        val round = j.callRoundsStarted
        if (round >= j.alertRound || round >= CALL_ROUNDS) return null
        var won = false
        graph.journeys.edit(j.id) {
            if (it.phase != Phase.ALERTING || it.callRoundsStarted != round) it
            else it.copy(callRoundsStarted = round + 1).also { won = true }
        } ?: return null
        return if (won) round else null
    }

    /** Records whether a call really started, so the screen and the all-clear can be truthful. */
    fun callPlaced(journeyId: String, contactId: String, ok: Boolean) {
        graph.journeys.edit(journeyId) {
            if (ok) it.copy(calledContacts = it.calledContacts + contactId) else it.copy(callFailures = it.callFailures + 1)
        }
    }

    fun isAlerting(id: String) = current()?.let { it.id == id && it.phase == Phase.ALERTING } == true

    fun alertContacts(): List<Contact> = recipients()

    fun Fix.toSaved() = SavedFix(latitude, longitude, accuracyMetres, time)
}
