// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.drive.AuthOutcome
import uk.jj.imsafe.drive.DriveClient
import uk.jj.imsafe.drive.DriveUploadWorker
import uk.jj.imsafe.system.DeviceInfo
import uk.jj.imsafe.system.Notify
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.theme.Safety

class DriveConnector(
    val busy: Boolean,
    val error: String?,
    val connect: () -> Unit,
    val disconnect: () -> Unit,
)

private suspend fun finishConnect(context: Context, token: String): String? {
    val graph = ImSafeApp.graph
    return try {
        val email = DriveClient.accountEmail(token)
        val folder = DriveClient.ensureFolder(token, graph.settings.value.driveFolderId)
        graph.settings.update { it.copy(driveConnected = true, driveEmail = email, driveFolderId = folder, driveNeedsSignIn = false) }
        Notify.cancel(context, Notify.ID_DRIVE)
        DriveUploadWorker.resumeWaiting(context)
        null
    } catch (e: Exception) {
        if (!DeviceInfo.online(context)) "No internet connection. Try again when you're online."
        else "Signed in, but Google Drive didn't answer. Try again in a moment."
    }
}

@Composable
fun rememberDriveConnector(): DriveConnector {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            when (val o = DriveClient.resultFromIntent(context, result.data)) {
                is AuthOutcome.Token -> error = finishConnect(context, o.accessToken)
                is AuthOutcome.NeedsUser -> error = "Sign-in wasn't finished."
                is AuthOutcome.Unavailable -> error = o.reason
            }
            busy = false
        }
    }
    return DriveConnector(
        busy = busy,
        error = error,
        connect = {
            if (!busy) {
                busy = true
                error = null
                scope.launch {
                    when (val o = DriveClient.authorize(context)) {
                        is AuthOutcome.Token -> {
                            error = finishConnect(context, o.accessToken); busy = false
                        }
                        is AuthOutcome.NeedsUser -> try {
                            launcher.launch(IntentSenderRequest.Builder(o.intent).build())
                        } catch (e: Exception) {
                            error = "Couldn't open Google sign-in."; busy = false
                        }
                        is AuthOutcome.Unavailable -> {
                            error = o.reason; busy = false
                        }
                    }
                }
            }
        },
        disconnect = {
            scope.launch {
                busy = true
                // First, so nothing can finish uploading while Google is being told.
                ImSafeApp.graph.settings.update { it.copy(driveConnected = false) }
                DriveUploadWorker.cancelAll(context, "Stopped: Google Drive was disconnected")
                (DriveClient.authorize(context) as? AuthOutcome.Token)?.let {
                    DriveClient.revoke(it.accessToken)
                    DriveClient.forgetToken(context, it.accessToken)
                }
                ImSafeApp.graph.settings.update { it.copy(driveConnected = false, driveEmail = null, driveNeedsSignIn = false) }
                busy = false
            }
        },
    )
}

@Composable
fun DriveSettingsScreen(onBack: () -> Unit, onHelp: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val drive = rememberDriveConnector()
    val context = LocalContext.current
    val repo = ImSafeApp.graph.settings
    Scaffold(topBar = { TopBar("Google Drive", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            when {
                settings.driveConnected && settings.driveNeedsSignIn -> Notice(
                    Icons.Rounded.ErrorOutline, "Sign in again",
                    "Google needs you to sign in again before photo links can go. Your texts are still being sent.",
                    tint = Safety.colors.alert, background = Safety.colors.alertSoft,
                )
                settings.driveConnected -> Notice(
                    Icons.Rounded.CheckCircle, "Connected",
                    "Photos go to the \"${DriveClient.FOLDER_NAME}\" folder in ${settings.driveEmail ?: "your Google Drive"}.",
                    tint = Safety.colors.ok, background = Safety.colors.okSoft,
                )
                else -> Notice(
                    Icons.Rounded.CloudOff, "Not connected",
                    "Your contacts still get your location, but not your photos. Connect Drive so they get a link to each photo.",
                    tint = Safety.colors.warn, background = Safety.colors.warnSoft,
                )
            }
            drive.error?.let {
                Spacer(Modifier.height(10.dp))
                Notice(Icons.Rounded.ErrorOutline, "Couldn't connect", it, tint = Safety.colors.alert, background = Safety.colors.alertSoft)
            }
            Spacer(Modifier.height(14.dp))
            if (!settings.driveConnected || settings.driveNeedsSignIn) {
                PrimaryButton(
                    if (settings.driveNeedsSignIn) "Sign in again" else "Connect Google Drive",
                    icon = Icons.Rounded.CloudUpload, busy = drive.busy, onClick = drive.connect,
                )
            }
            SectionTitle("Photos")
            GroupCard {
                SettingRow(
                    "Send photo links", "Each photo is uploaded and your contacts get a second text with a link to it.",
                    checked = settings.drivePhotoLinks, onCheckedChange = { v ->
                        repo.update { it.copy(drivePhotoLinks = v) }
                        if (!v) DriveUploadWorker.cancelAll(context, "Stopped: photo links were switched off")
                    },
                )
                Divider()
                SettingRow(
                    "Keep photos on this phone", "Turn off to delete each photo from the phone once it's safely in Drive.",
                    checked = settings.keepPhotosOnPhone, onCheckedChange = { v -> repo.update { it.copy(keepPhotosOnPhone = v) } },
                )
            }
            SectionTitle("About")
            GroupCard {
                SettingRow("How photos are shared", "What ImSafe can see, and who can open the photos.", onClick = onHelp)
            }
            if (settings.driveConnected) {
                Spacer(Modifier.height(20.dp))
                SecondaryButton("Disconnect Google Drive", onClick = drive.disconnect, enabled = !drive.busy)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Photos already in your Drive stay there. Any still waiting to upload are stopped; you can send them again from History.",
                    style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
