// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import android.appwidget.AppWidgetManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.FallDetector
import uk.jj.imsafe.system.PressCounter
import uk.jj.imsafe.system.ShakeDetector
import uk.jj.imsafe.tools.FakeCall
import uk.jj.imsafe.tools.SirenPlayer
import uk.jj.imsafe.ui.screens.walkHistoryLabel
import uk.jj.imsafe.walk.WalkEngine
import uk.jj.imsafe.widgets.DashboardWidget
import uk.jj.imsafe.widgets.PhotoWidget
import uk.jj.imsafe.widgets.WalkWidget
import uk.jj.imsafe.widgets.Widgets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Stage3Test {
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph
    private val t0 = 1_800_000_000_000L

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.settings.update { Settings(userName = "Jon", onboardingDone = true) }
        g.contacts.add("Sam Smith", "+447911123456")
        g.contacts.add("Mum", "+447911123457")
        g.journeys.current?.let { g.journeys.finish(it.id, EndReason.ENDED_BY_USER, t0) }
        g.journeys.hidden?.let { g.journeys.finishHidden(it.id, t0) }
        g.outbox.all.forEach { m -> g.outbox.edit(m.id) { it.copy(shareId = "old") } }
    }

    private fun texts(id: String, kind: SmsKind) = g.outbox.all.filter { it.kind == kind && it.shareId == "walk-$id" }

    // ---------- Panic ----------

    @Test fun panicWithCountdownChecksFirstThenAlerts() {
        g.settings.update { it.copy(panicCountdown = 10) }
        WalkEngine.panic(app, t0)
        val j = WalkEngine.current()!!
        assertEquals(JourneyKind.ALERT_ONLY, j.kind)
        assertEquals(Phase.CHECKING, j.phase)
        assertEquals(Reason.PANIC, j.reason)
        assertEquals(t0 + 10_000, j.checkEndsAt)
        // A second press while counting changes nothing.
        WalkEngine.panic(app, t0 + 2_000)
        assertEquals(t0 + 10_000, WalkEngine.current()!!.checkEndsAt)
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t0 + 9_000), 70, now = t0 + 9_000)
        WalkEngine.tick(app, t0 + 10_000)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
        val alerts = texts(j.id, SmsKind.ALERT)
        assertEquals(2, alerts.size)
        assertTrue(alerts[0].body.contains("used their panic trigger and didn't cancel it"))
    }

    @Test fun panicWithNoCountdownAlertsAtOnce() {
        g.settings.update { it.copy(panicCountdown = 0) }
        WalkEngine.panic(app, t0)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
        assertEquals(Reason.PANIC, WalkEngine.current()!!.reason)
    }

    @Test fun panicCancelledOnItsOwnEndsWithNothingSent() {
        WalkEngine.panic(app, t0)
        val id = WalkEngine.current()!!.id
        assertEquals(WalkEngine.CheckOutcome.CANCELLED, WalkEngine.passCheck(app, t0 + 3_000))
        assertNull(WalkEngine.current())
        assertEquals(0, g.outbox.all.count { it.shareId == "walk-$id" })
        val done = g.journeys.flow.value.history.last()
        assertEquals("Panic trigger, cancelled" to "Ended", walkHistoryLabel(done))
    }

    @Test fun panicDuringAWalkCarriesOnTheWalk() {
        val walk = WalkEngine.start(app, null, 30, false, null, now = t0)
        WalkEngine.panic(app, t0 + 60_000)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        assertEquals(WalkEngine.CheckOutcome.CANCELLED, WalkEngine.passCheck(app, t0 + 65_000))
        val after = WalkEngine.current()!!
        assertEquals(walk.id, after.id)
        assertEquals(Phase.WALKING, after.phase)
        assertEquals(walk.dueAt, after.dueAt)
    }

    @Test fun walkCheckPassedStopsTheCountdownAtOnce() {
        WalkEngine.start(app, null, 20, false, null, now = t0)
        WalkEngine.tick(app, t0 + 20 * 60_000L)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        assertEquals(WalkEngine.CheckOutcome.CHOOSE, WalkEngine.passCheck(app, t0 + 20 * 60_000L + 5_000))
        // Even if the user wanders off without choosing, no alert starts when the old check would have ended.
        WalkEngine.tick(app, t0 + 22 * 60_000L)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        WalkEngine.extend(app, 15, now = t0 + 21 * 60_000L)
        assertEquals(t0 + 36 * 60_000L, WalkEngine.current()!!.dueAt)
    }

    // ---------- Lone working ----------

    @Test fun loneWorkingShiftChecksInAndAlertsWhenMissed() {
        val j = WalkEngine.startShift(app, 30, null, now = t0)
        assertEquals(JourneyKind.LONE_WORK, j.kind)
        assertEquals(t0 + 30 * 60_000L, j.dueAt)
        WalkEngine.tick(app, t0 + 30 * 60_000L)
        var cur = WalkEngine.current()!!
        assertEquals(Phase.CHECKING, cur.phase)
        assertEquals(Reason.CHECK_IN, cur.reason)
        assertEquals(WalkEngine.CheckOutcome.CHECKED_IN, WalkEngine.passCheck(app, t0 + 30 * 60_000L + 4_000))
        cur = WalkEngine.current()!!
        assertEquals(Phase.WALKING, cur.phase)
        assertEquals(1, cur.checkIns)
        assertEquals(t0 + 60 * 60_000L + 4_000, cur.dueAt)

        // Early check-in from the notification resets the clock.
        WalkEngine.checkIn(app, t0 + 45 * 60_000L)
        assertEquals(t0 + 75 * 60_000L, WalkEngine.current()!!.dueAt)
        // Walk-only controls don't touch a shift.
        WalkEngine.extend(app, 10, now = t0 + 46 * 60_000L)
        assertEquals(t0 + 75 * 60_000L, WalkEngine.current()!!.dueAt)

        WalkEngine.tick(app, t0 + 75 * 60_000L)
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t0 + 75 * 60_000L + 50_000), 70, now = t0 + 75 * 60_000L + 50_000)
        WalkEngine.tick(app, t0 + 76 * 60_000L)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
        assertTrue(texts(j.id, SmsKind.ALERT)[0].body.contains("missed a lone-working check-in"))
        // A shift never ends itself by "arriving", and never sends a battery text.
        WalkEngine.cancelAlert(app, t0 + 77 * 60_000L)
        assertEquals("Alert, cancelled" to "Ended", walkHistoryLabel(g.journeys.flow.value.history.last()))
    }

    @Test fun fallStartsTheCheckWithItsOwnReason() {
        val j = WalkEngine.startShift(app, 60, null, now = t0)
        WalkEngine.startCheck(app, Reason.FALL, t0 + 5_000)
        assertEquals(Reason.FALL, WalkEngine.current()!!.reason)
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t0 + 60_000), 70, now = t0 + 60_000)
        WalkEngine.tick(app, t0 + 65_000)
        assertTrue(texts(j.id, SmsKind.ALERT)[0].body.contains("may have had a fall"))
    }

    @Test fun dangerPinOnAShiftLooksLikeARealCheckInLater() {
        WalkEngine.startShift(app, 60, null, now = t0)
        WalkEngine.tick(app, t0 + 60 * 60_000L)
        val before = WalkEngine.current()!!
        assertEquals(WalkEngine.CheckOutcome.CHECKED_IN, WalkEngine.outcomeFor(before))
        WalkEngine.duress(app, t0 + 60 * 60_000L + 2_000)
        // The shift still shows, checked in as if the real PIN had been used.
        assertEquals(before.id, WalkEngine.current()!!.id)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        val d = WalkEngine.hidden()!!
        assertEquals(Phase.DURESS, d.phase)
        assertEquals(Phase.CHECKING, d.duressDuring)
        assertEquals(2, texts(d.id, SmsKind.DURESS).size)
        // Once it's ended, history shows an ordinary ended shift.
        WalkEngine.tick(app, t0 + 60 * 60_000L + 31 * 60_000L)
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, t0 + 95 * 60_000L)
        assertEquals("Lone-working shift" to "Ended", walkHistoryLabel(g.journeys.flow.value.history.last()))
    }

    @Test fun dangerPinDuringAnAlertIsListedAsACancel() {
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        WalkEngine.duress(app, t0 + 30_000)
        WalkEngine.tick(app, t0 + 31 * 60_000L)
        val real = g.journeys.flow.value.history.last()
        assertEquals("Alert, cancelled" to "Ended", walkHistoryLabel(real))
    }

    // ---------- Test mode ----------

    @Test fun testModeSendsNothingButInvites() {
        g.settings.update { it.copy(testModeUntil = System.currentTimeMillis() + 60_000) }
        val t = System.currentTimeMillis()
        WalkEngine.startAlert(app, Reason.MANUAL, t)
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t + 1_000), 70, now = t + 1_000)
        WalkEngine.tick(app, t + 2_000)
        val id = WalkEngine.current()!!.id
        val alerts = texts(id, SmsKind.ALERT)
        assertEquals(2, alerts.size)
        assertTrue(alerts.all { it.state == SmsState.TEST })
        // Asking to send one directly still does nothing.
        SmsSender.send(app, alerts[0].id)
        assertEquals(SmsState.TEST, g.outbox.get(alerts[0].id)!!.state)
        // Invites still go, so a contact can accept.
        val invite = SmsSender.newMessage("+447911123456", "Sam", null, "hi", SmsKind.INVITE)
        SmsSender.queue(app, invite)
        assertTrue(g.outbox.get(invite.id)!!.state != SmsState.TEST)
        // It switches itself off.
        g.settings.update { it.copy(testModeUntil = System.currentTimeMillis() - 1) }
        assertFalse(g.settings.value.testMode())
    }

    // ---------- Detectors ----------

    @Test fun pressCounterNeedsFiveQuickPresses() {
        val c = PressCounter(5, 3_000, cooldownMs = 20_000)
        assertFalse((0 until 4).any { c.hit(it * 500L) })
        assertTrue(c.hit(2_000))
        // Cool-down: another burst straight after doesn't fire.
        assertFalse((1..5).any { c.hit(2_000 + it * 100L) })
        // Too slow never fires.
        val slow = PressCounter(5, 3_000)
        assertFalse((0 until 10).any { slow.hit(it * 1_000L) })
    }

    @Test fun shakeNeedsFiveSharpJolts() {
        val s = ShakeDetector()
        var t = 0L
        var fired = false
        // Ordinary walking: about 1.3 g peaks.
        repeat(200) { i -> fired = fired || s.sample(1.0 + 0.3 * kotlin.math.sin(i / 3.0), t); t += 20 }
        assertFalse(fired)
        repeat(5) {
            fired = fired || s.sample(3.2, t); t += 60
            fired = fired || s.sample(0.6, t); t += 140
        }
        assertTrue(fired)
    }

    @Test fun fallNeedsFallImpactAndStillness() {
        fun run(stillAfter: Boolean): Boolean {
            val f = FallDetector()
            var t = 0L
            var fired = false
            repeat(50) { fired = fired || f.sample(1.0, t); t += 20 }
            repeat(10) { fired = fired || f.sample(0.2, t); t += 20 } // 200 ms free fall
            fired = fired || f.sample(3.0, t); t += 20 // impact
            repeat(100) { i -> fired = fired || f.sample(if (i % 2 == 0) 1.6 else 0.5, t); t += 15 } // bouncing
            repeat(350) { i -> fired = fired || f.sample(if (stillAfter) 1.02 else 1.0 + if (i % 5 == 0) 0.9 else 0.0, t); t += 20 }
            return fired
        }
        assertTrue(run(stillAfter = true))
        assertFalse(run(stillAfter = false))
    }

    // ---------- Siren, fake call, widgets ----------

    @Test fun sirenSamplesLoopCleanly() {
        val pcm = SirenPlayer.samples()
        assertEquals((SirenPlayer.RATE * 0.8).toInt() * 2, pcm.size)
        assertTrue(pcm.maxOrNull()!! > 25_000)
        assertTrue(pcm.minOrNull()!! < -25_000)
    }

    @Test fun fakeCallSchedulesAndRings() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        g.settings.update { it.copy(fakeCallerName = "Gran") }
        val at = FakeCall.schedule(app, 30)
        assertNotNull(FakeCall.scheduledAt(app))
        assertTrue(at - System.currentTimeMillis() in 25_000..31_000)
        FakeCall.cancel(app)
        assertNull(FakeCall.scheduledAt(app))
        FakeCall.ring(app)
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        val n = shadowOf(nm).allNotifications.firstOrNull { it.channelId == FakeCall.CHANNEL }
        assertNotNull(n)
        assertEquals("Gran", n!!.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        assertNotNull(n.fullScreenIntent)
    }

    @Test fun widgetsDrawInEveryState() {
        val awm = AppWidgetManager.getInstance(app)
        val sm = shadowOf(awm)
        val photo = sm.createWidget(PhotoWidget::class.java, R.layout.widget_photo)
        val walk = sm.createWidget(WalkWidget::class.java, R.layout.widget_walk)
        val dash = sm.createWidget(DashboardWidget::class.java, R.layout.widget_dashboard)
        fun text(id: Int, view: Int) = sm.getViewFor(id).findViewById<android.widget.TextView>(view).text.toString()
        fun shown(id: Int, view: Int) = sm.getViewFor(id).findViewById<android.view.View>(view).visibility == android.view.View.VISIBLE

        Widgets.updateAll(app)
        assertEquals("Walk me home", text(walk, R.id.w_title))
        assertFalse(shown(walk, R.id.w_timer))
        assertTrue(text(dash, R.id.w_status).isNotEmpty())
        assertNotNull(sm.getViewFor(photo))

        val j = WalkEngine.start(app, uk.jj.imsafe.data.Place("Home", 53.48, -2.24), 20, false, null)
        Widgets.updateAll(app)
        assertEquals("To Home", text(walk, R.id.w_title))
        assertTrue(shown(walk, R.id.w_timer))
        assertTrue(shown(walk, R.id.w_add))
        assertEquals("Walking", text(dash, R.id.w_status))
        assertTrue(text(walk, R.id.w_sub).startsWith("Due by " + Templates.clock(j.dueAt)))

        WalkEngine.startCheck(app, Reason.TIME_UP)
        Widgets.updateAll(app)
        assertEquals("Are you OK?", text(walk, R.id.w_title))
        assertEquals("Are you OK?", text(dash, R.id.w_status))

        WalkEngine.passCheck(app)
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER)
        WalkEngine.startShift(app, 30, null)
        Widgets.updateAll(app)
        assertEquals("Lone working", text(walk, R.id.w_title))
        assertEquals("Check in", text(walk, R.id.w_add))
        assertEquals("On shift", text(dash, R.id.w_status))

        // A danger-PIN alert never shows.
        WalkEngine.duress(app)
        Widgets.updateAll(app)
        assertEquals("Walk me home", text(walk, R.id.w_title))
        assertNotNull(Widgets.photo(app))
    }
}
