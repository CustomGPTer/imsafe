// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.MessageWording
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Geo
import uk.jj.imsafe.walk.WalkEngine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WalkEngineTest {
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph
    private val t0 = 1_800_000_000_000L
    private val home = Place("Home", 53.4808, -2.2426)
    private val startFix = Fix(53.4700, -2.2600, 8f, t0)

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.settings.update { Settings(userName = "Jon") }
        g.contacts.add("Sam Smith", "+447911123456")
        g.contacts.add("Mum", "+447911123457")
        g.journeys.current?.let { g.journeys.finish(it.id, EndReason.ENDED_BY_USER, t0) }
        g.journeys.hidden?.let { g.journeys.finishHidden(it.id, t0) }
    }

    private fun texts(kind: SmsKind) = g.outbox.all.filter { it.kind == kind && it.shareId == "walk-" + WalkEngine.current()?.id }
    private fun textsFor(id: String, kind: SmsKind) = g.outbox.all.filter { it.kind == kind && it.shareId == "walk-$id" }

    @Test fun fullAlertJourney() {
        val j = WalkEngine.start(app, home, 20, tellContacts = true, startFix = startFix, now = t0)
        assertEquals(Phase.WALKING, j.phase)
        assertEquals(t0 + 20 * 60_000L, j.dueAt)
        assertEquals(2, textsFor(j.id, SmsKind.SET_OFF).size)
        assertTrue(textsFor(j.id, SmsKind.SET_OFF)[0].body.contains("walking to Home and should be there by"))

        WalkEngine.tick(app, t0 + 10 * 60_000L)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)

        val due = j.dueAt
        WalkEngine.tick(app, due)
        val checking = WalkEngine.current()!!
        assertEquals(Phase.CHECKING, checking.phase)
        assertEquals(Reason.TIME_UP, checking.reason)
        assertEquals(due + 60_000L, checking.checkEndsAt)

        // Check runs out: alert starts. The location is fresh, so the first round goes at once.
        WalkEngine.onFix(app, Fix(53.475, -2.25, 10f, due + 59_000L), 80, now = due + 59_000L)
        WalkEngine.tick(app, due + 60_000L)
        var cur = WalkEngine.current()!!
        assertEquals(Phase.ALERTING, cur.phase)
        assertEquals(1, cur.alertRound)
        val alerts = textsFor(j.id, SmsKind.ALERT)
        assertEquals(2, alerts.size)
        assertTrue(alerts[0].body.startsWith("ImSafe ALERT: Jon didn't check in after their walk at"))
        assertTrue(alerts[0].body.contains("https://maps.google.com/?q=53.47500,-2.25000"))

        // Racing ticks never send a round twice.
        WalkEngine.tick(app, due + 61_000L)
        WalkEngine.tick(app, due + 61_000L)
        assertEquals(2, textsFor(j.id, SmsKind.ALERT).size)
        assertEquals(0, textsFor(j.id, SmsKind.UPDATE).size)

        // Calls: round 0 can be claimed once only.
        assertEquals(0, WalkEngine.claimCallRound())
        assertNull(WalkEngine.claimCallRound())

        // Five minutes later: an update round.
        WalkEngine.tick(app, due + 60_000L + 5 * 60_000L)
        assertEquals(2, textsFor(j.id, SmsKind.UPDATE).size)
        cur = WalkEngine.current()!!
        assertEquals(2, cur.alertRound)
        assertEquals(1, WalkEngine.claimCallRound())

        // Both contacts got the alert, so both hear that it's off.
        textsFor(j.id, SmsKind.ALERT).forEach { m -> g.outbox.edit(m.id) { it.copy(state = SmsState.SENT, everSent = true) } }
        WalkEngine.cancelAlert(app, due + 7 * 60_000L)
        assertNull(WalkEngine.current())
        assertEquals(2, textsFor(j.id, SmsKind.ALL_CLEAR).size)
        assertEquals(EndReason.ALERT_CANCELLED, g.journeys.flow.value.history.last().endReason)
    }

    @Test fun firstAlertWaitsBrieflyForALocation() {
        val j = WalkEngine.start(app, null, 10, false, null, now = t0)
        WalkEngine.startAlert(app, Reason.MANUAL, now = t0 + 1_000)
        assertEquals(0, textsFor(j.id, SmsKind.ALERT).size)
        WalkEngine.tick(app, t0 + 1_000 + WalkEngine.FIRST_ALERT_WAIT_MS)
        val alerts = textsFor(j.id, SmsKind.ALERT)
        assertEquals(2, alerts.size)
        assertTrue(alerts[0].body.contains("pressed their alert button"))
        assertTrue(alerts[0].body.contains("Location not found yet. If it's found"))
    }

    @Test fun alertWithNoWalkRunning() {
        assertNull(WalkEngine.current())
        WalkEngine.startAlert(app, Reason.MANUAL, now = t0)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
    }

    @Test fun extendFromACheck() {
        val j = WalkEngine.start(app, home, 15, false, startFix, now = t0)
        WalkEngine.tick(app, j.dueAt)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        // Adding time is not an answer to the check; only the PIN is.
        WalkEngine.extend(app, 10, now = j.dueAt + 5_000)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        WalkEngine.passCheck(app, j.dueAt + 5_000)
        WalkEngine.extend(app, 10, now = j.dueAt + 5_000)
        val cur = WalkEngine.current()!!
        assertEquals(Phase.WALKING, cur.phase)
        assertEquals(j.dueAt + 5_000 + 10 * 60_000L, cur.dueAt)
        assertNull(cur.checkEndsAt)
    }

    @Test fun dangerPinSendsHiddenAlertThenStops() {
        val j = WalkEngine.start(app, home, 15, false, startFix, now = t0)
        WalkEngine.tick(app, j.dueAt)
        WalkEngine.duress(app, now = j.dueAt + 10_000)
        val h = WalkEngine.hidden()!!
        assertEquals(Phase.DURESS, h.phase)
        val d = textsFor(h.id, SmsKind.DURESS)
        assertEquals(2, d.size)
        assertTrue(d[0].body.contains("HIDDEN ALERT"))
        // Location updates keep going quietly.
        WalkEngine.tick(app, j.dueAt + 10_000 + 5 * 60_000L)
        assertEquals(2, textsFor(h.id, SmsKind.UPDATE).size)
        // No calls in a hidden alert.
        assertNull(WalkEngine.claimCallRound())
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, j.dueAt + 6 * 60_000L)
        WalkEngine.tick(app, j.dueAt + 10_000 + WalkEngine.DURESS_MINUTES * 60_000L)
        assertNull(WalkEngine.hidden())
        assertEquals(EndReason.DURESS, g.journeys.flow.value.history.last().endReason)
    }

    @Test fun arrivingEndsTheWalk() {
        val j = WalkEngine.start(app, home, 20, true, startFix, now = t0)
        WalkEngine.onFix(app, Fix(53.4809, -2.2427, 12f, t0 + 600_000), 70, now = t0 + 600_000)
        assertNotNull(WalkEngine.current())
        WalkEngine.onFix(app, Fix(53.4809, -2.2427, 12f, t0 + 610_000), 70, now = t0 + 610_000)
        assertNull(WalkEngine.current())
        assertEquals(EndReason.ARRIVED, g.journeys.flow.value.history.last().endReason)
        assertEquals(2, textsFor(j.id, SmsKind.HOME_SAFE).size)
    }

    @Test fun arrivingWithoutTellingSendsNothing() {
        val j = WalkEngine.start(app, home, 20, false, startFix, now = t0)
        WalkEngine.onFix(app, Fix(53.4809, -2.2427, 12f, t0 + 600_000), 70, now = t0 + 600_000)
        assertNotNull(WalkEngine.current())
        WalkEngine.onFix(app, Fix(53.4809, -2.2427, 12f, t0 + 610_000), 70, now = t0 + 610_000)
        assertNull(WalkEngine.current())
        assertEquals(0, g.outbox.all.count { it.shareId == "walk-" + j.id })
    }

    @Test fun stoppedMovingAsksIfOk() {
        g.settings.update { it.copy(stoppedCheck = true, stoppedMinutes = 5) }
        WalkEngine.start(app, home, 40, false, startFix, now = t0)
        WalkEngine.onFix(app, Fix(53.4701, -2.2601, 10f, t0 + 60_000), 80, now = t0 + 60_000)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        WalkEngine.onFix(app, Fix(53.4701, -2.2600, 10f, t0 + 5 * 60_000L + 1), 80, now = t0 + 5 * 60_000L + 1)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        assertEquals(Reason.STOPPED, WalkEngine.current()!!.reason)
    }

    @Test fun movingDoesNotTriggerStopped() {
        g.settings.update { it.copy(stoppedCheck = true, stoppedMinutes = 5) }
        WalkEngine.start(app, home, 40, false, startFix, now = t0)
        for (i in 1..10) {
            WalkEngine.onFix(app, Fix(53.4700 + i * 0.0006, -2.2600 + i * 0.0010, 10f, t0 + i * 60_000L), 80, now = t0 + i * 60_000L)
        }
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
    }

    @Test fun offRouteAsksIfOk() {
        g.settings.update { it.copy(offRouteCheck = true, offRouteMetres = 300) }
        WalkEngine.start(app, home, 40, false, startFix, now = t0)
        // About 1.5 km south of the line between start and home.
        WalkEngine.onFix(app, Fix(53.4580, -2.2500, 10f, t0 + 60_000), 80, now = t0 + 60_000)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        WalkEngine.onFix(app, Fix(53.4575, -2.2495, 10f, t0 + 90_000), 80, now = t0 + 90_000)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        assertEquals(Reason.OFF_ROUTE, WalkEngine.current()!!.reason)
    }

    @Test fun batteryTextOnlyOnce() {
        val j = WalkEngine.start(app, home, 40, false, startFix, now = t0)
        WalkEngine.onFix(app, Fix(53.4710, -2.2590, 10f, t0 + 60_000), 9, now = t0 + 60_000)
        WalkEngine.onFix(app, Fix(53.4720, -2.2580, 10f, t0 + 90_000), 8, now = t0 + 90_000)
        val b = textsFor(j.id, SmsKind.BATTERY)
        assertEquals(2, b.size)
        assertTrue(b[0].body.contains("battery is nearly flat"))
    }

    @Test fun endingAWalkClearsIt() {
        val j = WalkEngine.start(app, null, 10, true, startFix, now = t0)
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, now = t0 + 60_000)
        assertNull(WalkEngine.current())
        assertEquals(2, textsFor(j.id, SmsKind.HOME_SAFE).size)
        assertNull(WalkEngine.tick(app, t0 + 2 * 3600_000L))
    }

    @Test fun nextEventTimes() {
        val j = WalkEngine.start(app, null, 10, false, startFix, now = t0)
        assertEquals(j.dueAt, WalkEngine.nextEventAt())
        WalkEngine.tick(app, j.dueAt)
        assertEquals(j.dueAt + 60_000L, WalkEngine.nextEventAt())
    }
}

class GeoAndWalkTextTest {
    @Test fun distances() {
        val londonToManchester = Geo.distance(51.5074, -0.1278, 53.4808, -2.2426)
        assertTrue(londonToManchester in 260_000.0..265_000.0)
        assertTrue(Geo.distance(53.0, -2.0, 53.0, -2.0) < 0.001)
    }

    @Test fun pathDistance() {
        // Start and end due east-west; a point 1 km north of the middle.
        val off = Geo.distanceFromPath(53.0, -2.0, 53.0, -1.9, 53.009, -1.95)
        assertTrue(off in 950.0..1050.0)
        // On the line.
        assertTrue(Geo.distanceFromPath(53.0, -2.0, 53.0, -1.9, 53.0, -1.95) < 5.0)
        // Behind the start counts as distance from the start.
        val behind = Geo.distanceFromPath(53.0, -2.0, 53.0, -1.9, 53.0, -2.02)
        assertTrue(behind in 1200.0..1400.0)
    }

    @Test fun walkingTime() {
        assertEquals(5, Geo.walkingMinutes(50.0, 1.3))
        // 1.2 km straight, streets 30% longer, at 1.3 m/s = 20 minutes.
        assertEquals(20, Geo.walkingMinutes(1200.0, 1.3))
    }

    @Test fun walkTemplatesHaveNoUnknownFields() {
        val w = MessageWording()
        listOf(w.setOff, w.homeSafe, w.alert, w.update, w.allClear, w.duress, w.battery, WalkEngine.SHUTDOWN_TEXT).forEach {
            assertTrue(it, Templates.unknownTokens(it).isEmpty())
        }
    }

    @Test fun alertWordingReadsWell() {
        val out = Templates.render(
            MessageWording().alert,
            MessageValues(name = "Jon", time = 0, reason = Templates.reasonText(Reason.HOLD_RELEASED), battery = 30),
        )
        assertTrue(out.contains("Jon let go of the screen and didn't enter their PIN at"))
        assertTrue(out.contains("Battery 30%."))
        assertNotNull(out)
    }

    @Test fun setOffWithoutAPlace() {
        val out = Templates.render(MessageWording().setOff, MessageValues(name = "Jon", time = 0, due = 0))
        assertTrue(out.contains("Jon is walking home and should be there by"))
    }
}
