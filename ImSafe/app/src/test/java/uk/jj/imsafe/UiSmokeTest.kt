// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.imsafe.capture.ShareCoordinator
import uk.jj.imsafe.data.AcceptedBy
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.ui.screens.AboutScreen
import uk.jj.imsafe.ui.screens.AppearanceScreen
import uk.jj.imsafe.ui.screens.ChangePinScreen
import uk.jj.imsafe.ui.screens.ContactDetailScreen
import uk.jj.imsafe.ui.screens.ContactsScreen
import uk.jj.imsafe.ui.screens.DriveSettingsScreen
import uk.jj.imsafe.ui.screens.HelpScreen
import uk.jj.imsafe.ui.screens.HelpTopicScreen
import uk.jj.imsafe.ui.screens.HelpTopics
import uk.jj.imsafe.ui.screens.HistoryScreen
import uk.jj.imsafe.ui.screens.HomeScreen
import uk.jj.imsafe.ui.screens.IntroScreen
import uk.jj.imsafe.ui.screens.NameScreen
import uk.jj.imsafe.ui.screens.OnboardingScreen
import uk.jj.imsafe.ui.screens.PermissionsScreen
import uk.jj.imsafe.ui.screens.SettingsScreen
import uk.jj.imsafe.ui.screens.ShareDetailScreen
import uk.jj.imsafe.ui.screens.WordingEditScreen
import uk.jj.imsafe.ui.screens.WordingListScreen
import uk.jj.imsafe.ui.screens.AddContactScreen
import uk.jj.imsafe.ui.theme.ImSafeTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class UiSmokeTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val graph get() = ImSafeApp.graph

    @Before fun setUp() {
        org.robolectric.shadows.ShadowLog.stream = System.out
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        graph.contacts.all.forEach { graph.contacts.remove(it.id) }
        graph.settings.update { uk.jj.imsafe.data.Settings() }
    }

    /** PINs are checked away from the screen's own thread, so give the answer a moment to arrive. */
    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun show(dark: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { ImSafeTheme(if (dark) ThemeChoice.DARK else ThemeChoice.LIGHT) { content() } }
        compose.waitForIdle()
    }

    @Test fun onboardingWalkThrough() {
        var finished = false
        show { OnboardingScreen(null, {}, {}, onFinished = { finished = true }) }
        compose.onNodeWithText("Welcome to ImSafe").assertIsDisplayed()
        compose.onNodeWithText("Get started").performClick()
        compose.onNodeWithText("Before you start").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("I understand").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()
        compose.onNodeWithText("What should we call you?").assertIsDisplayed()
        compose.onNodeWithText("Your name").performTextInput("Jon")
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Choose a PIN").assertIsDisplayed()
        listOf("1", "2", "3", "4").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Enter it again").assertIsDisplayed()
        listOf("1", "2", "3", "4").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Confirm PIN").performClick()
        waitFor("A few permissions")
        compose.onNodeWithText("A few permissions").assertIsDisplayed()
        compose.onNodeWithText("Carry on for now").performClick()
        compose.onNodeWithText("Who should know?").assertIsDisplayed()
        compose.onNodeWithText("Skip for now").performClick()
        compose.onNodeWithText("Send photos as links").assertIsDisplayed()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("You're all set").assertIsDisplayed()
        compose.onNodeWithText("Go to ImSafe").performClick()
        assertTrue(finished)
        assertEquals("Jon", graph.settings.value.userName)
        assertTrue(graph.settings.value.onboardingDone)
        assertTrue(graph.pin.check("1234"))
        assertTrue(!graph.pin.check("4321"))
    }

    @Test fun pinMismatchStartsAgain() {
        graph.settings.update { it.copy(safetyAcknowledged = true, userName = "Jon") }
        show { OnboardingScreen(null, {}, {}, {}) }
        compose.onNodeWithText("Get started").performClick()
        compose.onNodeWithText("I understand").performClick()
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Next").performClick()
        if (graph.pin.isSet) compose.onNodeWithText("Choose a new PIN").performClick()
        listOf("1", "1", "1", "1").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Next").performClick()
        listOf("2", "2", "2", "2").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Confirm PIN").performClick()
        compose.onNodeWithText("Those didn't match. Start again.").assertIsDisplayed()
        compose.onNodeWithText("Choose a PIN").assertIsDisplayed()
    }

    @Test fun homeWithNoContactsShowsBlocker() {
        graph.settings.update { it.copy(onboardingDone = true, userName = "Jon") }
        show { HomeScreen(onNavigate = {}) }
        compose.onNodeWithText("Not ready yet").assertIsDisplayed()
        compose.onAllNodesWithText("No one to tell")[0].assertIsDisplayed()
        compose.onNodeWithText("Photo").assertIsDisplayed()
        compose.onNodeWithText("Taxi").assertIsDisplayed()
    }

    @Test fun homeLightThemeAndContacts() {
        graph.contacts.add("Sam Smith", "+447911123456")!!.also {
            graph.contacts.markAccepted(it.id, AcceptedBy.REPLY, 1L)
        }
        graph.contacts.add("Mum", "+447911123457")
        org.robolectric.Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.SEND_SMS, android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        show(dark = false) { HomeScreen(onNavigate = {}) }
        compose.onNodeWithText("1 of 2 accepted").assertIsDisplayed()
        compose.onNodeWithText("Mum hasn't confirmed yet").assertExists()
    }

    @Test fun contactsFlow() {
        val c = graph.contacts.add("Sam Smith", "+447911123456")!!
        var opened: String? = null
        show { ContactsScreen(onBack = {}, onAdd = {}, onOpen = { opened = it }) }
        compose.onNodeWithText("Sam Smith").assertIsDisplayed()
        compose.onNodeWithText("Not invited yet").assertIsDisplayed()
        compose.onNodeWithText("Send invite").performClick()
        compose.onNodeWithText("Invite Sam").assertIsDisplayed()
        compose.onNodeWithText("Hi Sam", substring = true).assertExists()
        compose.onAllNodesWithText("Send invite")[1].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ContactStatus.WAITING, graph.contacts.get(c.id)!!.status)
        // No SMS permission in tests: the invite is kept, marked as waiting for permission.
        val invite = graph.outbox.all.last { it.kind == SmsKind.INVITE }
        assertEquals(SmsState.NO_PERMISSION, invite.state)
        compose.onNodeWithText("Waiting for reply").assertIsDisplayed()
        compose.onNodeWithText("They've agreed").performClick()
        compose.onNodeWithText("Yes, they've agreed").performClick()
        assertEquals(ContactStatus.ACCEPTED, graph.contacts.get(c.id)!!.status)
        compose.onNodeWithText("Details").performClick()
        assertEquals(c.id, opened)
    }

    @Test fun addContactValidates() {
        var added: String? = null
        show { AddContactScreen(onBack = {}, onAdded = { added = it }) }
        compose.onNodeWithText("Name").performTextInput("Dad")
        compose.onNodeWithText("Mobile number").performTextInput("0161")
        compose.onNodeWithText("Add contact").assertIsNotEnabled()
        compose.onNodeWithText("Mobile number").performTextInput(" 234 5678")
        compose.onNodeWithText("This looks like a landline. Landlines usually can't get texts.").assertExists()
        compose.onNodeWithText("Add contact").assertIsEnabled().performClick()
        assertTrue(added != null)
        assertEquals("+441612345678", graph.contacts.get(added!!)!!.number)
    }

    @Test fun contactDetailRenders() {
        val c = graph.contacts.add("Sam Smith", "+447911123456")!!
        show { ContactDetailScreen(c.id, onBack = {}) }
        compose.onNodeWithText("Gets photo and taxi messages").assertExists()
        compose.onNodeWithText("Remove Sam").performScrollTo().performClick()
        compose.onNodeWithText("Remove").performClick()
        assertTrue(graph.contacts.get(c.id) == null)
    }

    @Test fun settingsPagesRender() {
        show { SettingsScreen(onBack = {}, onNavigate = {}) }
        compose.onNodeWithText("Read number plates").assertExists()
        compose.onNodeWithText("Message wording").performScrollTo().assertIsDisplayed()
    }

    @Test fun plateSwitchSaves() {
        show { SettingsScreen(onBack = {}, onNavigate = {}) }
        compose.onNodeWithText("Read number plates").performClick()
        assertTrue(graph.settings.value.plateReader)
    }

    @Test fun otherSettingsRender() {
        show { NameScreen(onBack = {}) }
        compose.onNodeWithText("Save").assertExists()
    }

    @Test fun appearanceRenders() {
        show { AppearanceScreen(onBack = {}) }
        compose.onNodeWithText("Light").performClick()
        assertEquals(ThemeChoice.LIGHT, graph.settings.value.theme)
    }

    @Test fun permissionsRender() {
        show { PermissionsScreen(onBack = {}) }
        compose.onNodeWithText("Send texts").assertExists()
        compose.onNodeWithText("Read replies").assertExists()
    }

    @Test fun wordingEditorPreviewAndSave() {
        show { WordingEditScreen("TAXI", onBack = {}) }
        compose.onNodeWithText("Plate: AB12 CDE", substring = true).assertExists()
        compose.onNodeWithText("Save").performScrollTo().performClick()
    }

    @Test fun wordingListRenders() {
        show { WordingListScreen(onBack = {}, onOpen = {}) }
        compose.onNodeWithText("Invite").assertExists()
    }

    @Test fun changePinNeedsOldPin() {
        graph.pin.set("2468")
        show { ChangePinScreen(onBack = {}) }
        compose.onNodeWithText("Enter your current PIN").assertIsDisplayed()
        listOf("1", "1", "1", "1").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Check").performClick()
        waitFor("That's not right. Try again.")
        compose.onNodeWithText("That's not right. Try again.").assertIsDisplayed()
        listOf("2", "4", "6", "8").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Check").performClick()
        waitFor("Choose a PIN")
        compose.onNodeWithText("Choose a PIN").assertIsDisplayed()
    }

    @Test fun driveAndAboutAndHelpRender() {
        show { DriveSettingsScreen(onBack = {}, onHelp = {}) }
        compose.onNodeWithText("Not connected").assertExists()
    }

    @Test fun aboutRenders() {
        show { AboutScreen(onBack = {}, onNavigate = {}) }
        compose.onNodeWithText("Open-source licences").performClick()
        compose.onNodeWithText("Close").performClick()
    }

    @Test fun helpRenders() {
        show { HelpScreen(onBack = {}, onOpen = {}) }
        compose.onNodeWithText("Taxi").assertExists()
    }

    @Test fun everyHelpTopicRenders() {
        val key = androidx.compose.runtime.mutableStateOf(HelpTopics.photo.key)
        show { HelpTopicScreen(key.value, onBack = {}) }
        for (t in HelpTopics.all) {
            key.value = t.key
            compose.waitForIdle()
            compose.onNodeWithText(t.summary).assertExists()
        }
    }

    @Test fun introRuns() {
        var done = false
        show { IntroScreen(onDone = { done = true }) }
        compose.mainClock.advanceTimeBy(4_000)
        compose.waitForIdle()
        assertTrue(done)
    }

    @Test fun shareWithoutPermissionsIsKeptAndShown() {
        val c = graph.contacts.add("Sam Smith", "+447911123456")!!
        graph.settings.update { it.copy(userName = "Jon") }
        val fix = CompletableDeferred<Fix?>(Fix(53.47, -2.29, 9f, System.currentTimeMillis()))
        val id = ShareCoordinator.send(app, ShareKind.TAXI, null, fix)
        // The send runs on the app's own scope; wait for it.
        val deadline = System.currentTimeMillis() + 5_000
        while (graph.outbox.forShare(id).none { it.state != SmsState.QUEUED } && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val msgs = graph.outbox.forShare(id)
        assertEquals(1, msgs.size)
        assertEquals(c.id, msgs[0].contactId)
        assertTrue(msgs[0].body.startsWith("ImSafe: Jon is getting into a taxi at"))
        assertTrue(msgs[0].body.contains("https://maps.google.com/?q=53.47000,-2.29000"))
        assertEquals(SmsState.NO_PERMISSION, msgs[0].state)

        show { HistoryScreen(onBack = {}, onOpen = {}) }
        compose.onNodeWithText("Texts not allowed").assertExists()
    }

    @Test fun shareDetailRenders() {
        graph.contacts.add("Sam Smith", "+447911123456")
        val fix = CompletableDeferred<Fix?>().apply { complete(null) }
        val id = ShareCoordinator.send(app, ShareKind.PHOTO, null, fix)
        val deadline = System.currentTimeMillis() + 5_000
        while (graph.outbox.forShare(id).isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(graph.outbox.forShare(id).first().body.contains("Location not found yet"))
        show { ShareDetailScreen(id, onBack = {}) }
        compose.onNodeWithText("No location was found").assertExists()
    }


    @Test fun captureScreenWithoutCameraSendsLocation() {
        graph.contacts.add("Sam Smith", "+447911123456")
        graph.contacts.add("Mum", "+447911123457")
        graph.settings.update { it.copy(userName = "Jon") }
        val vm = uk.jj.imsafe.capture.CaptureViewModel(app)
        var closed = false
        show { uk.jj.imsafe.capture.CaptureScreen(vm, ShareKind.TAXI, onClose = { closed = true }) }
        compose.onNodeWithText("The camera isn't allowed").assertIsDisplayed()
        compose.onNodeWithText("Sends straight away to Sam and Mum").assertIsDisplayed()
        compose.onNodeWithText("Location isn't allowed").assertIsDisplayed()
        compose.onNodeWithText("Send my location now").performClick()
        val deadline = System.currentTimeMillis() + 10_000
        while (graph.outbox.all.none { it.kind == SmsKind.TAXI } && System.currentTimeMillis() < deadline) Thread.sleep(20)
        compose.waitForIdle()
        compose.onNodeWithText("Texts aren't allowed").assertIsDisplayed()
        compose.onNodeWithText("Done").performScrollTo().performClick()
        assertTrue(closed)
        assertEquals(2, graph.outbox.all.count { it.kind == SmsKind.TAXI })
    }

    @Test fun captureScreenWithNoContacts() {
        val vm = uk.jj.imsafe.capture.CaptureViewModel(app)
        show { uk.jj.imsafe.capture.CaptureScreen(vm, ShareKind.PHOTO, onClose = {}) }
        compose.onNodeWithText("No one to send it to").assertIsDisplayed()
        compose.onNodeWithText("Add a contact").assertIsDisplayed()
    }
}
