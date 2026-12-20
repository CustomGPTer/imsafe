// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.MutableStateFlow
import uk.jj.imsafe.drive.DriveUploadWorker
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.ui.screens.AboutScreen
import uk.jj.imsafe.ui.screens.AddContactScreen
import uk.jj.imsafe.ui.screens.AppearanceScreen
import uk.jj.imsafe.ui.screens.ChangePinScreen
import uk.jj.imsafe.ui.screens.ContactDetailScreen
import uk.jj.imsafe.ui.screens.ContactsScreen
import uk.jj.imsafe.ui.screens.DriveSettingsScreen
import uk.jj.imsafe.ui.screens.HelpScreen
import uk.jj.imsafe.ui.screens.HelpTopicScreen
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
import uk.jj.imsafe.ui.screens.encode
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.ui.theme.isDark

class MainActivity : FragmentActivity() {
    /** A screen asked for from a notification or another screen. */
    private val pendingRoute = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        pendingRoute.value = intent?.getStringExtra(EXTRA_ROUTE)
        setContent {
            val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
            val dark = isDark(settings.theme)
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                )
                onDispose {}
            }
            ImSafeTheme(settings.theme) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AppRoot(pendingRoute, savedInstanceState == null)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute.value = it }
    }

    override fun onResume() {
        super.onResume()
        // Anything that was waiting for a permission or a sign-in gets another go.
        SmsSender.releaseWaiting(this)
        SmsSender.scheduleRetry(this, 5, java.util.concurrent.TimeUnit.SECONDS)
        val s = ImSafeApp.graph.settings.value
        if (s.driveConnected && !s.driveNeedsSignIn) DriveUploadWorker.resumeWaiting(this)
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

private val forward = slideInHorizontally(initialOffsetX = { it / 5 }) + fadeIn()
private val backward = slideOutHorizontally(targetOffsetX = { it / 5 }) + fadeOut()

@Composable
private fun AppRoot(pendingRoute: MutableStateFlow<String?>, freshStart: Boolean) {
    val settings = ImSafeApp.graph.settings
    var introShown by rememberSaveable { mutableStateOf(!freshStart || !settings.value.openingAnimation) }
    if (!introShown) {
        IntroScreen(onDone = { introShown = true })
        return
    }
    val nav = rememberNavController()
    val start = if (settings.value.onboardingDone) "home" else "onboarding"
    val route by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(route) {
        val r = route ?: return@LaunchedEffect
        pendingRoute.value = null
        if (settings.value.onboardingDone) nav.navigate(r) { launchSingleTop = true }
    }

    NavHost(
        navController = nav,
        startDestination = start,
        enterTransition = { forward },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { backward },
    ) {
        composable("onboarding") { entry ->
            val invite by entry.savedStateHandle.getStateFlow<String?>("invite", null).collectAsStateWithLifecycle()
            OnboardingScreen(
                inviteId = invite,
                onInviteShown = { entry.savedStateHandle["invite"] = null },
                onAddContact = { nav.navigate("contact-add") },
                onFinished = {
                    nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                },
            )
        }
        composable("home") { HomeScreen(onNavigate = { nav.navigate(it) { launchSingleTop = true } }) }
        composable("contacts") { entry ->
            val invite by entry.savedStateHandle.getStateFlow<String?>("invite", null).collectAsStateWithLifecycle()
            ContactsScreen(
                onBack = { nav.back() },
                onAdd = { nav.navigate("contact-add") },
                onOpen = { nav.navigate("contact/$it") },
                inviteId = invite,
                onInviteShown = { entry.savedStateHandle["invite"] = null },
            )
        }
        composable("contact-add") {
            AddContactScreen(onBack = { nav.back() }, onAdded = { id ->
                nav.previousBackStackEntry?.savedStateHandle?.set("invite", id)
                nav.popBackStack()
            })
        }
        composable("contact/{id}") { e -> ContactDetailScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.back() }) }
        composable("settings") { SettingsScreen(onBack = { nav.back() }, onNavigate = { nav.navigate(it) }) }
        composable("settings/name") { NameScreen(onBack = { nav.back() }) }
        composable("settings/pin") { ChangePinScreen(onBack = { nav.back() }) }
        composable("settings/appearance") { AppearanceScreen(onBack = { nav.back() }) }
        composable("settings/wording") { WordingListScreen(onBack = { nav.back() }, onOpen = { nav.navigate("settings/wording/$it") }) }
        composable("settings/wording/{kind}") { e -> WordingEditScreen(e.arguments?.getString("kind").orEmpty(), onBack = { nav.back() }) }
        composable("permissions") { PermissionsScreen(onBack = { nav.back() }) }
        composable("drive") { DriveSettingsScreen(onBack = { nav.back() }, onHelp = { nav.navigate("help/drive") }) }
        composable("history") { HistoryScreen(onBack = { nav.back() }, onOpen = { nav.navigate("share/$it") }) }
        composable("share/{id}") { e -> ShareDetailScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.back() }) }
        composable("help") { HelpScreen(onBack = { nav.back() }, onOpen = { nav.navigate("help/$it") }) }
        composable("help/{key}") { e -> HelpTopicScreen(e.arguments?.getString("key").orEmpty(), onBack = { nav.back() }) }
        composable("about") { AboutScreen(onBack = { nav.back() }, onNavigate = { nav.navigate(it) }) }
        composable("walk") {
            uk.jj.imsafe.ui.screens.WalkScreen(onBack = { nav.back() }, onNewWalk = { nav.navigate("walk/new") { popUpTo("walk") { inclusive = true } } })
        }
        composable("walk/new") { entry ->
            val picked by entry.savedStateHandle.getStateFlow<String?>("picked", null).collectAsStateWithLifecycle()
            uk.jj.imsafe.ui.screens.WalkSetupScreen(
                picked = uk.jj.imsafe.ui.screens.decodePlace(picked),
                onPickedUsed = { entry.savedStateHandle["picked"] = null },
                onBack = { nav.back() },
                onPickOnMap = { nav.navigate("walk/map") },
                onStarted = { nav.navigate("walk") { popUpTo("walk/new") { inclusive = true } } },
                onNavigate = { nav.navigate(it) },
            )
        }
        composable("walk/map") {
            uk.jj.imsafe.ui.screens.MapPickScreen(saveOnly = false, onBack = { nav.back() }, onWalkHere = { place ->
                nav.previousBackStackEntry?.savedStateHandle?.set("picked", place.encode())
                nav.popBackStack()
            })
        }
        composable("settings/walk") { uk.jj.imsafe.ui.screens.WalkSettingsScreen(onBack = { nav.back() }) }
        composable("settings/places") { uk.jj.imsafe.ui.screens.PlacesScreen(onBack = { nav.back() }, onAdd = { nav.navigate("settings/places/add") }) }
        composable("settings/places/add") { uk.jj.imsafe.ui.screens.MapPickScreen(saveOnly = true, onBack = { nav.back() }, onWalkHere = {}) }
        composable("settings/danger") { uk.jj.imsafe.ui.screens.DangerPinScreen(onBack = { nav.back() }) }
        composable("settings/panic") { uk.jj.imsafe.ui.screens.PanicSettingsScreen(onBack = { nav.back() }, onHelp = { nav.navigate("help/panic") }) }
        composable("settings/siren") { uk.jj.imsafe.ui.screens.SirenSettingsScreen(onBack = { nav.back() }) }
        composable("fakecall") { uk.jj.imsafe.ui.screens.FakeCallScreen(onBack = { nav.back() }) }
        composable("settings/shortcuts") { uk.jj.imsafe.ui.screens.ShortcutsScreen(onBack = { nav.back() }) }
        composable("settings/test") { uk.jj.imsafe.ui.screens.TestModeScreen(onBack = { nav.back() }) }
        composable("settings/advanced") { uk.jj.imsafe.ui.screens.AdvancedScreen(onBack = { nav.back() }, onNavigate = { nav.navigate(it) }) }
        composable("settings/lone") {
            uk.jj.imsafe.ui.screens.LoneWorkingScreen(
                onBack = { nav.back() }, onStartShift = { nav.navigate("shift") }, onHelp = { nav.navigate("help/lone") },
            )
        }
        composable("shift") { uk.jj.imsafe.ui.screens.ShiftScreen(onBack = { nav.back() }) }
    }
}

/** Goes back one screen, or to Home if the screen was opened from a notification. */
private fun NavHostController.back() {
    if (!popBackStack()) navigate("home")
}
