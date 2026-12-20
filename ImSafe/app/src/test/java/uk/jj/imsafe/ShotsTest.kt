// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.imsafe.data.AcceptedBy
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.SavedFix
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.Share
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.tools.PretendCallScreen
import uk.jj.imsafe.ui.screens.HomeScreen
import uk.jj.imsafe.ui.screens.SettingsScreen
import uk.jj.imsafe.ui.screens.ShiftScreen
import uk.jj.imsafe.ui.screens.WalkScreen
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.walk.EmergencyScreen
import uk.jj.imsafe.walk.WalkEngine
import java.io.File

/** Draws the app's real screens, with made-up people and places, for the website. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xhdpi")
class ShotsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph
    private val out = File("build/shots").apply { mkdirs() }

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        shadowOf(app).grantPermissions(
            android.Manifest.permission.SEND_SMS, android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
            android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.CAMERA,
            android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_PHONE_STATE,
        )
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.journeys.current?.let { g.journeys.finish(it.id, EndReason.ENDED_BY_USER, 0) }
        g.settings.update {
            Settings(
                userName = "Alex", onboardingDone = true, safetyAcknowledged = true,
                places = listOf(Place("Home", 53.4794, -2.2453), Place("Work", 53.4839, -2.2446)),
                shakeTrigger = true, panicCountdown = 10,
                helpSeen = setOf("walk", "photo", "taxi", "lone"),
            )
        }
        val now = System.currentTimeMillis()
        listOf("Sam Taylor" to "+447911123456", "Mum" to "+447911123457", "Priya Shah" to "+447911123458").forEach { (n, num) ->
            g.contacts.add(n, num)?.let { c -> g.contacts.markAccepted(c.id, AcceptedBy.REPLY, now) }
        }
        g.pin.set("1234")
    }

    private fun shot(name: String, settle: Long = 1_200, content: @Composable () -> Unit) {
        compose.setContent { ImSafeTheme(ThemeChoice.DARK) { content() } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(settle)
        compose.waitForIdle()
        val v = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun sampleShares() {
        val now = System.currentTimeMillis()
        val contacts = g.contacts.all
        listOf(
            Triple(ShareKind.TAXI, now - 46 * 60_000L, "AB12 CDE"),
            Triple(ShareKind.PHOTO, now - 3 * 3_600_000L, null),
        ).forEach { (kind, at, plate) ->
            val id = java.util.UUID.randomUUID().toString()
            g.shares.put(Share(id, kind, at, plate = plate, recipients = contacts.map { it.id }, linkState = LinkState.SENT))
            contacts.forEach { c ->
                val m = SmsSender.newMessage(c.number, c.name, c.id, "x", if (kind == ShareKind.TAXI) SmsKind.TAXI else SmsKind.PHOTO, id, at)
                g.outbox.put(m.copy(state = SmsState.DELIVERED))
            }
        }
    }

    @Test fun home() {
        sampleShares()
        shot("home") { HomeScreen(onNavigate = {}) }
    }

    @Test fun walk() {
        val now = System.currentTimeMillis()
        val j = WalkEngine.start(app, Place("Home", 53.4794, -2.2453), 24, true, null, now - 6 * 60_000L)
        g.journeys.edit(j.id) {
            it.copy(lastFix = SavedFix(53.4712, -2.2382, 8f, now - 4_000), startFix = SavedFix(53.4680, -2.2350, 9f, now - 6 * 60_000L))
        }
        shot("walk") { WalkScreen(onBack = {}, onNewWalk = {}) }
    }

    @Test fun check() {
        WalkEngine.start(app, Place("Home", 53.4794, -2.2453), 20, false, null)
        WalkEngine.startCheck(app, Reason.TIME_UP)
        g.journeys.current?.let { cur -> g.journeys.edit(cur.id) { it.copy(checkEndsAt = System.currentTimeMillis() + 47_000) } }
        shot("check", settle = 400) { EmergencyScreen(onClose = {}) }
    }

    @Test fun alert() {
        val now = System.currentTimeMillis()
        WalkEngine.start(app, Place("Home", 53.4794, -2.2453), 20, false, null)
        val cur = g.journeys.current!!
        g.journeys.edit(cur.id) {
            it.copy(
                phase = uk.jj.imsafe.data.Phase.ALERTING, reason = Reason.TIME_UP, alertStartedAt = now - 70_000, alertRound = 1,
                nextRoundAt = now + 3 * 60_000L + 50_000, lastFix = SavedFix(53.4712, -2.2382, 8f, now - 5_000),
            )
        }
        g.contacts.all.forEachIndexed { i, c ->
            val m = SmsSender.newMessage(c.number, c.name, c.id, "x", SmsKind.ALERT, "walk-" + cur.id, now - 60_000)
            g.outbox.put(m.copy(state = if (i == 2) SmsState.SENT else SmsState.DELIVERED))
        }
        shot("alert") { EmergencyScreen(onClose = {}) }
    }

    @Test fun shift() {
        val now = System.currentTimeMillis()
        val j = WalkEngine.startShift(app, 60, null, now - 2 * 3_600_000L - 20 * 60_000L)
        g.journeys.edit(j.id) { it.copy(checkIns = 2, dueAt = now + 38 * 60_000L) }
        g.settings.update { it.copy(fallDetection = true, loneWorking = true) }
        shot("shift") { ShiftScreen(onBack = {}) }
    }

    @Test fun fakeCall() {
        g.settings.update { it.copy(fakeCallerName = "Mum") }
        shot("fake-call", settle = 300) { PretendCallScreen("Mum", startAnswered = false, onAnswer = {}, onEnd = {}) }
    }

    @Test fun settings() {
        shot("settings") { SettingsScreen(onBack = {}, onNavigate = {}) }
    }
}
