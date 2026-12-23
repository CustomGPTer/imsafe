// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.tools.FakeCall
import uk.jj.imsafe.tools.PretendCallScreen
import uk.jj.imsafe.tools.SirenScreen
import uk.jj.imsafe.ui.screens.AdvancedScreen
import uk.jj.imsafe.ui.screens.FakeCallScreen
import uk.jj.imsafe.ui.screens.HelpScreen
import uk.jj.imsafe.ui.screens.HomeScreen
import uk.jj.imsafe.ui.screens.LoneWorkingScreen
import uk.jj.imsafe.ui.screens.PanicSettingsScreen
import uk.jj.imsafe.ui.screens.SettingsScreen
import uk.jj.imsafe.ui.screens.ShiftScreen
import uk.jj.imsafe.ui.screens.ShortcutsScreen
import uk.jj.imsafe.ui.screens.TestModeScreen
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.walk.EmergencyScreen
import uk.jj.imsafe.walk.WalkEngine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class Stage3UiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.settings.update { Settings(userName = "Jon", onboardingDone = true) }
        g.contacts.add("Sam Smith", "+447911123456")
        g.pin.set("1234")
        g.duressPin.set("9999")
        g.journeys.current?.let { g.journeys.finish(it.id, EndReason.ENDED_BY_USER, 0) }
        g.journeys.hidden?.let { g.journeys.finishHidden(it.id, 0) }
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { ImSafeTheme(ThemeChoice.DARK) { content() } }
        compose.waitForIdle()
    }

    private fun pin(digits: String) {
        digits.forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText("OK").performClick()
        Thread.sleep(600)
        compose.waitForIdle()
    }

    @Test fun shiftCheckInScreen() {
        WalkEngine.startShift(app, 30, null)
        WalkEngine.startCheck(app, Reason.CHECK_IN)
        show { EmergencyScreen(onClose = {}) }
        compose.onNodeWithText("It's time to check in.", substring = true).assertIsDisplayed()
        pin("1234")
        compose.onNodeWithText("Checked in").assertIsDisplayed()
        compose.onNodeWithText("Next check-in at", substring = true).assertIsDisplayed()
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        assertEquals(1, WalkEngine.current()!!.checkIns)
    }

    @Test fun dangerPinAtShiftCheckLooksTheSame() {
        WalkEngine.startShift(app, 30, null)
        WalkEngine.startCheck(app, Reason.CHECK_IN)
        show { EmergencyScreen(onClose = {}) }
        pin("9999")
        compose.onNodeWithText("Checked in").assertIsDisplayed()
        compose.onNodeWithText("Next check-in at", substring = true).assertIsDisplayed()
        assertEquals(Phase.DURESS, WalkEngine.hidden()!!.phase)
        // The shift carries on showing, exactly as after the real PIN.
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        assertEquals(1, WalkEngine.current()!!.checkIns)
    }

    @Test fun panicCheckCancelsAndDangerPinLooksTheSame() {
        WalkEngine.panic(app)
        show { EmergencyScreen(onClose = {}) }
        compose.onNodeWithText("A panic trigger went off.", substring = true).assertIsDisplayed()
        pin("1234")
        compose.onNodeWithText("Cancelled").assertIsDisplayed()
        compose.onNodeWithText("Nothing was sent.").assertIsDisplayed()
        assertNull(WalkEngine.current())
    }

    @Test fun panicDangerPin() {
        val j = WalkEngine.panic(app).let { WalkEngine.current()!! }
        show { EmergencyScreen(onClose = {}) }
        pin("9999")
        compose.onNodeWithText("Cancelled").assertIsDisplayed()
        compose.onNodeWithText("Nothing was sent.").assertIsDisplayed()
        assertEquals(1, g.outbox.all.count { it.kind == SmsKind.DURESS && it.shareId == "walk-" + j.id })
    }

    @Test fun shiftScreenStartsChecksInAndEnds() {
        show { ShiftScreen(onBack = {}) }
        compose.onNodeWithText("Start a lone-working shift").assertIsDisplayed()
        compose.onNodeWithText("30 min").performClick()
        compose.onNodeWithText("Start shift").performScrollTo().performClick()
        compose.waitForIdle()
        val j = WalkEngine.current()!!
        assertEquals(JourneyKind.LONE_WORK, j.kind)
        assertEquals(30, j.intervalMinutes)
        compose.onNodeWithText("Check in now").performScrollTo().performClick()
        assertEquals(1, WalkEngine.current()!!.checkIns)
        compose.onNodeWithText("End shift").performScrollTo().performClick()
        compose.onNodeWithText("End your shift").assertIsDisplayed()
        pin("1234")
        assertNull(WalkEngine.current())
        compose.onNodeWithText("Shift ended").assertIsDisplayed()
    }

    @Test fun panicSettingsToggle() {
        show { PanicSettingsScreen(onBack = {}, onHelp = {}) }
        compose.onNodeWithText("Shake hard").performClick()
        assertTrue(g.settings.value.shakeTrigger)
        compose.onNodeWithText("Press power 5 times").performClick()
        assertTrue(g.settings.value.powerTrigger)
        compose.onNodeWithText("Try it on your phone first").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("None").performScrollTo().performClick()
        assertEquals(0, g.settings.value.panicCountdown)
    }

    @Test fun testModeScreenAndHomeBanner() {
        show { TestModeScreen(onBack = {}) }
        compose.onNodeWithText("Turn on for 1 hour").performClick()
        assertTrue(g.settings.value.testMode())
        compose.onNodeWithText("Turn test mode off").assertIsDisplayed()
    }

    @Test fun homeShowsToolsAndBanner() {
        g.settings.update { it.copy(testModeUntil = System.currentTimeMillis() + 60_000, loneWorking = true) }
        show { HomeScreen(onNavigate = {}) }
        compose.onNodeWithText("Test mode until", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Lone working").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Siren").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fake call").performScrollTo().assertIsDisplayed()
    }

    @Test fun fakeCallSetupSchedulesAndCancels() {
        show { FakeCallScreen(onBack = {}) }
        compose.onNodeWithText("30 s").performClick()
        assertEquals(30, g.settings.value.fakeCallDelaySeconds)
        compose.onNodeWithText("Start").performScrollTo().performClick()
        assertNotNull(FakeCall.scheduledAt(app))
        compose.onNodeWithText("Ringing at", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel the fake call").performScrollTo().performClick()
        assertNull(FakeCall.scheduledAt(app))
    }

    @Test fun pretendCallAnswersAndEnds() {
        var ended = false
        show { PretendCallScreen("Gran", startAnswered = false, onAnswer = {}, onEnd = { ended = true }) }
        compose.onNodeWithText("Gran").assertIsDisplayed()
        compose.onNodeWithText("Incoming call").assertIsDisplayed()
        compose.onNodeWithText("Answer").performClick()
        compose.onNodeWithText("0:0", substring = true).assertExists()
        compose.onNodeWithText("Speaker").assertExists()
        compose.onNodeWithText("End call").performClick()
        assertTrue(ended)
        // Nothing on the call screen mentions ImSafe.
        assertTrue(compose.onAllNodesWithText("ImSafe", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun sirenScreenStopsAndAlerts() {
        var stopped = false
        var alerted = false
        show { SirenScreen(flash = false, onStop = { stopped = true }, onAlert = { alerted = true; WalkEngine.startAlert(app, Reason.MANUAL) }) }
        compose.onNodeWithText("Alert my contacts too").performClick()
        assertTrue(alerted)
        compose.onNodeWithText("Alerting your contacts…").assertIsDisplayed()
        compose.onNodeWithText("STOP").performClick()
        assertTrue(stopped)
    }

    @Test fun advancedAndLoneWorkingSettings() {
        var went: String? = null
        show { AdvancedScreen(onBack = {}, onNavigate = { went = it }) }
        compose.onNodeWithText("Lone working").performClick()
        assertEquals("settings/lone", went)
    }

    @Test fun loneWorkingSettingsSwitch() {
        show { LoneWorkingScreen(onBack = {}, onStartShift = {}, onHelp = {}) }
        compose.onAllNodesWithText("Lone working")[0].performClick()
        assertTrue(g.settings.value.loneWorking)
        compose.onNodeWithText("Fall detection").performScrollTo().performClick()
        assertTrue(g.settings.value.fallDetection)
        compose.onNodeWithText("2 hours").performScrollTo().performClick()
        assertEquals(120, g.settings.value.loneIntervalMinutes)
    }

    @Test fun settingsListsTheNewSections() {
        show { SettingsScreen(onBack = {}, onNavigate = {}) }
        compose.onNodeWithText("Panic triggers").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Widgets and tile").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Test mode").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lone working for people who work alone", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun shortcutsTileChoice() {
        show { ShortcutsScreen(onBack = {}) }
        compose.onNodeWithText("Siren").performScrollTo().performClick()
        assertEquals(uk.jj.imsafe.data.TileAction.SIREN, g.settings.value.tileAction)
    }

    @Test fun helpListsEveryGuide() {
        show { HelpScreen(onBack = {}, onOpen = {}) }
        listOf("Panic triggers", "Siren", "Fake call", "Lone working", "Test mode", "Widgets and tile").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
    }
}
