// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.ui.screens.DangerPinScreen
import uk.jj.imsafe.ui.screens.HomeScreen
import uk.jj.imsafe.ui.screens.PlacesScreen
import uk.jj.imsafe.ui.screens.WalkScreen
import uk.jj.imsafe.ui.screens.WalkSettingsScreen
import uk.jj.imsafe.ui.screens.WalkSetupScreen
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.walk.EmergencyScreen
import uk.jj.imsafe.walk.WalkEngine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WalkUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.settings.update { Settings(userName = "Jon", onboardingDone = true, places = listOf(Place("Home", 53.48, -2.24))) }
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
        // The PIN check runs off the main thread.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("OK").fetchSemanticsNodes().isEmpty() || true }
        Thread.sleep(600)
        compose.waitForIdle()
    }

    @Test fun setupTimerWalkAndStart() {
        var started = false
        show { WalkSetupScreen(null, {}, {}, {}, onStarted = { started = true }, onNavigate = {}) }
        compose.onNodeWithText("Just a timer").performClick()
        compose.onNodeWithText("30 min").performClick()
        compose.onNodeWithText("Check in by").assertIsDisplayed()
        compose.onNodeWithText("Start walk").assertIsEnabled().performClick()
        assertTrue(started)
        val j = WalkEngine.current()!!
        assertNull(j.destination)
        assertTrue(j.dueAt - j.startedAt in 30 * 60_000L - 5_000..30 * 60_000L + 5_000)
    }

    @Test fun setupWithPlaceAndNoLocationAsksForATime() {
        show { WalkSetupScreen(null, {}, {}, {}, {}, {}) }
        compose.onNodeWithText("Home").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Couldn't find where you are, so choose a time:").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Start walk").assertIsEnabled()
    }

    @Test fun cantStartWithoutContacts() {
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        show { WalkSetupScreen(null, {}, {}, {}, {}, {}) }
        compose.onNodeWithText("Just a timer").performClick()
        compose.onNodeWithText("No one to alert").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start walk").assertIsNotEnabled()
    }

    @Test fun walkScreenShowsCountdownAndEndsWithPin() {
        WalkEngine.start(app, null, 20, false, null)
        show { WalkScreen(onBack = {}, onNewWalk = {}) }
        compose.onNodeWithText("Timer walk").assertIsDisplayed()
        compose.onNodeWithText("+10 min").performClick()
        compose.onNodeWithText("I'm there - end walk").performClick()
        compose.onNodeWithText("End your walk").assertIsDisplayed()
        pin("1234")
        assertNull(WalkEngine.current())
        assertEquals(EndReason.ENDED_BY_USER, g.journeys.flow.value.history.last().endReason)
    }

    @Test fun checkScreenWrongThenRightPin() {
        val j = WalkEngine.start(app, null, 20, false, null)
        // Time has run out.
        WalkEngine.tick(app, j.dueAt)
        g.journeys.edit(j.id) { it.copy(dueAt = System.currentTimeMillis() - 1_000, checkEndsAt = System.currentTimeMillis() + 60_000) }
        var closed = false
        show { EmergencyScreen(onClose = { closed = true }) }
        compose.onNodeWithText("Are you OK?").assertIsDisplayed()
        pin("1111")
        compose.onNodeWithText("That's not your PIN. Try again.").assertIsDisplayed()
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        pin("1234")
        compose.onNodeWithText("Thanks. What now?").assertIsDisplayed()
        compose.onNodeWithText("+10 min").performClick()
        assertTrue(closed)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        // Time had run out, so the 10 minutes count from now.
        val due = WalkEngine.current()!!.dueAt - System.currentTimeMillis()
        assertTrue(due in 9 * 60_000L..10 * 60_000L + 2_000)
        assertTrue(j.id == WalkEngine.current()!!.id)
    }

    /** Everything a watcher can see on the screen now. */
    private fun words(): List<String> = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("text") { true }).fetchSemanticsNodes()
        .flatMap { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text } }

    @Test fun dangerPinLooksExactlyLikeTheRealOne() {
        fun walkThrough(code: String): List<List<String>> {
            val seen = mutableListOf<List<String>>()
            pin(code); seen += words()
            compose.onNodeWithText("I'm there - end my walk").performClick()
            compose.waitForIdle(); seen += words()
            return seen
        }
        val due = System.currentTimeMillis() + 20 * 60_000L
        val round = androidx.compose.runtime.mutableIntStateOf(0)
        WalkEngine.start(app, null, 20, true, null)
        WalkEngine.startCheck(app, Reason.STOPPED)
        g.journeys.edit(WalkEngine.current()!!.id) { it.copy(dueAt = due) }
        show { androidx.compose.runtime.key(round.intValue) { EmergencyScreen(onClose = {}) } }
        val real = walkThrough("1234")
        assertNull(WalkEngine.current())
        assertNull(WalkEngine.hidden())

        val j = WalkEngine.start(app, null, 20, true, null)
        WalkEngine.startCheck(app, Reason.STOPPED)
        g.journeys.edit(j.id) { it.copy(dueAt = due) }
        compose.runOnIdle { round.intValue = 1 }
        compose.waitForIdle()
        val danger = walkThrough("9999")
        assertEquals(real, danger)
        // The walk has ended on screen, but the hidden alert carries on and nobody is told all is well.
        assertNull(WalkEngine.current())
        val h = WalkEngine.hidden()!!
        assertEquals(Phase.DURESS, h.phase)
        assertEquals(1, g.outbox.all.count { it.kind == SmsKind.DURESS && it.shareId == "walk-" + h.id })
        assertEquals(0, g.outbox.all.count { it.kind == SmsKind.HOME_SAFE && it.shareId == "walk-" + j.id })
    }

    @Test fun alertScreenCancelsWithPin() {
        WalkEngine.startAlert(app, Reason.MANUAL)
        show { EmergencyScreen(onClose = {}) }
        // No text has gone yet, so it must not say one has.
        assertTrue(compose.onAllNodesWithText("Your contacts have been alerted").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Alerting your contacts…").assertIsDisplayed()
        compose.onNodeWithText("I'm OK - cancel the alert").performScrollTo().performClick()
        pin("1234")
        compose.onNodeWithText("Alert cancelled").assertIsDisplayed()
        compose.onNodeWithText("Nobody had been told yet, so nothing more was sent.").assertIsDisplayed()
        assertNull(WalkEngine.current())
    }

    @Test fun homeShowsWalkTileThenActiveWalk() {
        show { HomeScreen(onNavigate = {}) }
        compose.onNodeWithText("Walk me home").assertIsDisplayed()
        compose.onNodeWithText("Hold for help").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { WalkEngine.start(app, Place("Home", 53.48, -2.24), 20, false, null) }
        compose.waitForIdle()
        compose.onNodeWithText("Walking to Home").assertIsDisplayed()
    }

    @Test fun dangerPinMustDifferFromPin() {
        g.duressPin.clear()
        show { DangerPinScreen(onBack = {}) }
        compose.onNodeWithText("Set a danger PIN").performScrollTo().performClick()
        // It asks who you are first.
        compose.onNodeWithText("Enter your current PIN").assertIsDisplayed()
        "1234".forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText("Check").performClick()
        Thread.sleep(800)
        compose.waitForIdle()
        "1234".forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText("Next").performClick()
        "1234".forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText("Confirm PIN").performClick()
        Thread.sleep(800)
        compose.waitForIdle()
        compose.onNodeWithText("Your danger PIN must be different from your normal PIN.").assertIsDisplayed()
        assertTrue(!g.duressPin.isSet)
    }

    @Test fun walkSettingsAndPlacesRender() {
        show { WalkSettingsScreen(onBack = {}) }
        compose.onAllNodesWithText("2 min")[0].performClick()
        assertEquals(120, g.settings.value.checkSeconds)
        compose.onNodeWithText("Stopped moving").performScrollTo().performClick()
        assertTrue(g.settings.value.stoppedCheck)
    }

    @Test fun placesRender() {
        show { PlacesScreen(onBack = {}, onAdd = {}) }
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Add a place").assertIsDisplayed()
    }
}
