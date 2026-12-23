// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.ui.components.HoldButton
import uk.jj.imsafe.ui.screens.ChangePinScreen
import uk.jj.imsafe.ui.screens.DangerPinScreen
import uk.jj.imsafe.ui.screens.ShiftScreen
import uk.jj.imsafe.ui.screens.WalkScreen
import uk.jj.imsafe.ui.screens.WordingEditScreen
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.walk.WalkEngine

/** Screens put right in 1.0.4, run as if the phone's animations were switched off. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AuditUiTest {
    @get:Rule val compose = createComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.settings.update { Settings(userName = "Jon", onboardingDone = true) }
        g.contacts.all.forEach { g.contacts.remove(it.id) }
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

    private fun type(digits: String, button: String) {
        digits.forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText(button).performClick()
        Thread.sleep(800)
        compose.waitForIdle()
    }

    @Test fun theHoldIsTwoSecondsEvenWithAnimationsOff() {
        var sent = 0
        show { HoldButton("Hold for help", "Keep holding", androidx.compose.ui.graphics.Color.Red, onDone = { sent++ }) }
        compose.mainClock.autoAdvance = false
        val b = compose.onNodeWithText("Hold for help", useUnmergedTree = false)
        b.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, sent)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(0, sent)
        compose.onRoot().performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2_200)
        assertEquals(1, sent)
        compose.onRoot().performTouchInput { up() }
    }

    @Test fun aScreenReaderNeedsTwoTaps() {
        var sent = 0
        show { HoldButton("Hold for help", "Keep holding", androidx.compose.ui.graphics.Color.Red, onDone = { sent++ }) }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Hold for help").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0, sent)
        compose.onNodeWithText("Tap again to confirm").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        assertEquals(1, sent)
    }

    @Test fun theNormalPinCantBecomeTheDangerPin() {
        show { ChangePinScreen(onBack = {}) }
        type("1234", "Check")
        type("9999", "Next")
        type("9999", "Confirm PIN")
        compose.onNodeWithText("You can't use that PIN. Choose a different one.").assertIsDisplayed()
        assertTrue(g.pin.check("1234"))
        assertTrue(g.duressPin.check("9999"))
    }

    @Test fun turningOffTheDangerPinNeedsThePin() {
        show { DangerPinScreen(onBack = {}) }
        compose.onNodeWithText("Turn off danger PIN").performScrollTo().performClick()
        type("5555", "Check")
        compose.onNodeWithText("That's not right. Try again.").assertIsDisplayed()
        assertTrue(g.duressPin.isSet)
        type("1234", "Check")
        assertTrue(g.duressPin.isSet)
        compose.onNodeWithText("Turn off").performClick()
        compose.waitForIdle()
        assertFalse(g.duressPin.isSet)
    }

    @Test fun aShiftCantStartOverAWalk() {
        WalkEngine.start(app, null, 30, false, null)
        show { ShiftScreen(onBack = {}) }
        compose.onNodeWithText("A walk is already running").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start shift").assertIsNotEnabled()
    }

    @Test fun aRebuiltHoldScreenShowsTheSameCountdown() {
        WalkEngine.start(app, null, 30, false, null)
        WalkEngine.setHoldMode(app, true)
        WalkEngine.holdReleased(app, System.currentTimeMillis() - 4_000)
        show { WalkScreen(onBack = {}, onNewWalk = {}) }
        compose.onNodeWithText("You let go. Enter your PIN, or your contacts are alerted.").assertIsDisplayed()
        type("1234", "OK")
        assertEquals(null, WalkEngine.current()!!.holdEndsAt)
        compose.onNodeWithText("Put your thumb on the circle and keep it there.").assertIsDisplayed()
    }

    @Test fun unusableWordingCantBeSaved() {
        g.settings.update { it.copy(wording = it.wording.copy(alert = "{link}")) }
        show { WordingEditScreen("ALERT", onBack = {}) }
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Photo link").assertDoesNotExist()
    }
}
