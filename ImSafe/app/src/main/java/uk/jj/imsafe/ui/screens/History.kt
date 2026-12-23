// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.drive.DriveUploadWorker
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.Panel
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.theme.Safety
import java.io.File
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val shares by ImSafeApp.graph.shares.flow.collectAsStateWithLifecycle()
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val invites = outbox.messages.filter { it.kind == SmsKind.INVITE }.sortedByDescending { it.createdAt }
    val journeys by ImSafeApp.graph.journeys.flow.collectAsStateWithLifecycle()
    // A danger-PIN alert is still quietly running, but it must already look finished here.
    val hidden = journeys.hidden?.copy(endReason = uk.jj.imsafe.data.EndReason.DURESS)
    // One that still shows as an ordinary walk is listed as that walk, not twice.
    val walks = (journeys.history + listOfNotNull(hidden)).filterNot { it.shadow }.sortedByDescending { it.startedAt }
    Scaffold(topBar = { TopBar("History", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val list = shares.shares.sortedByDescending { it.createdAt }
            if (walks.isNotEmpty()) {
                SectionTitle("Walks and alerts")
                GroupCard {
                    walks.take(20).forEachIndexed { i, w ->
                        if (i > 0) Divider()
                        val (title, status) = walkHistoryLabel(w)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleSmall)
                                Text(whenText(w.startedAt), style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                status,
                                style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted,
                            )
                        }
                    }
                }
            }
            if (list.isEmpty() && invites.isEmpty() && walks.isEmpty()) {
                Panel {
                    Text("Nothing sent yet", style = MaterialTheme.typography.titleMedium)
                    Text("Photos, taxi messages and invites will appear here.", style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
                }
            }
            if (list.isNotEmpty()) {
                SectionTitle("Photo and taxi")
                GroupCard {
                    list.forEachIndexed { i, s ->
                        if (i > 0) Divider()
                        ShareRow(s, outbox, onClick = { onOpen(s.id) })
                    }
                }
            }
            if (invites.isNotEmpty()) {
                SectionTitle("Invites")
                GroupCard {
                    invites.take(20).forEachIndexed { i, m ->
                        if (i > 0) Divider()
                        MessageLine(m, title = m.contactName, subtitle = whenText(m.createdAt))
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/**
 * How a finished walk, shift or alert is listed. A danger-PIN one is shown exactly as the real
 * cancel would have been, so the history never gives it away.
 */
fun walkHistoryLabel(w: uk.jj.imsafe.data.Journey): Pair<String, String> {
    val duress = w.endReason == uk.jj.imsafe.data.EndReason.DURESS
    val reason = if (duress) {
        if (w.duressDuring == uk.jj.imsafe.data.Phase.ALERTING) uk.jj.imsafe.data.EndReason.ALERT_CANCELLED else uk.jj.imsafe.data.EndReason.ENDED_BY_USER
    } else w.endReason
    val alerted = if (duress) w.duressDuring == uk.jj.imsafe.data.Phase.ALERTING else w.alertStartedAt != null
    val title = when {
        alerted && reason == uk.jj.imsafe.data.EndReason.ALERT_CANCELLED -> "Alert, cancelled"
        w.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK -> "Lone-working shift"
        w.kind == uk.jj.imsafe.data.JourneyKind.ALERT_ONLY -> "Panic trigger, cancelled"
        w.destination != null -> "Walk to ${w.destination.name}"
        else -> "Timer walk"
    }
    val status = if (w.test) "Practice" else when (reason) {
        uk.jj.imsafe.data.EndReason.ARRIVED -> "Arrived"
        uk.jj.imsafe.data.EndReason.ALERT_CANCELLED -> "Ended"
        else -> "Ended"
    }
    return title to status
}

fun smsStateText(m: OutgoingSms): String = when (m.state) {
    SmsState.QUEUED -> "Waiting to send"
    SmsState.SENDING -> "Sending"
    SmsState.SENT -> "Sent"
    SmsState.DELIVERED -> "Delivered"
    SmsState.FAILED -> if (SmsSender.outlook(m, System.currentTimeMillis()) == uk.jj.imsafe.sms.SmsOutlook.RETRYING) "Trying again" else "Didn't send"
    SmsState.NO_PERMISSION -> "Texts not allowed"
    SmsState.TEST -> "Test - not sent"
    SmsState.CANCELLED -> "Not sent"
}

@Composable
private fun MessageLine(m: OutgoingSms, title: String, subtitle: String) {
    val color = when (m.state) {
        SmsState.SENT, SmsState.DELIVERED -> Safety.colors.ok
        SmsState.FAILED, SmsState.NO_PERMISSION, SmsState.CANCELLED -> Safety.colors.warn
        else -> Safety.colors.muted
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            m.lastError?.takeIf { m.state == SmsState.FAILED || m.state == SmsState.CANCELLED }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Safety.colors.warn)
            }
            if (SmsSender.canTryAgain(m, System.currentTimeMillis())) {
                val context = LocalContext.current
                Spacer(Modifier.height(6.dp))
                uk.jj.imsafe.ui.components.SmallButton("Try again", outlined = true) { SmsSender.tryAgain(context, m.id) }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(smsStateText(m), style = MaterialTheme.typography.labelMedium, color = color)
    }
}

private fun kindName(k: SmsKind) = when (k) {
    SmsKind.PHOTO -> "Location"
    SmsKind.TAXI -> "Taxi message"
    SmsKind.PHOTO_LINK -> "Photo link"
    SmsKind.LOCATION_FOLLOW_UP -> "Location (sent later)"
    SmsKind.INVITE -> "Invite"
    SmsKind.SET_OFF -> "Setting off"
    SmsKind.HOME_SAFE -> "Arrived"
    SmsKind.ALERT -> "Alert"
    SmsKind.UPDATE -> "Alert update"
    SmsKind.ALL_CLEAR -> "All clear"
    SmsKind.DURESS -> "Hidden alert"
    SmsKind.BATTERY -> "Battery low"
}

@Composable
fun ShareDetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val shares by ImSafeApp.graph.shares.flow.collectAsStateWithLifecycle()
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val s = shares.shares.firstOrNull { it.id == id }
    var thumb by remember { mutableStateOf<ImageBitmap?>(null) }
    var confirmSend by remember { mutableStateOf(false) }
    LaunchedEffect(s?.photoPath) {
        thumb = s?.photoPath?.let { path -> withContext(Dispatchers.IO) { loadThumb(File(path)) } }
    }
    Scaffold(
        topBar = { TopBar(if (s?.kind == ShareKind.TAXI) "Taxi" else "Photo + location", onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        if (s == null) {
            Column(Modifier.padding(pad).padding(18.dp)) { Text("This has been removed from history.") }
            return@Scaffold
        }
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(whenText(s.createdAt), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(12.dp))
            thumb?.let {
                Image(
                    it, contentDescription = "The photo",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(22.dp)),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.height(12.dp))
            }
            GroupCard {
                Row(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Location", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (s.latitude != null && s.longitude != null)
                                "Within ${s.accuracyMetres?.roundToInt() ?: "?"} m" + (s.fixTime?.let { " · fixed at ${Templates.clock(it)}" } ?: "")
                            else "No location was found",
                            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
                        )
                    }
                }
                if (s.plate != null) {
                    Divider()
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Plate", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(s.plate, style = MaterialTheme.typography.titleSmall)
                    }
                }
                if (s.linkState != LinkState.NOT_USED) {
                    Divider()
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Photo link", style = MaterialTheme.typography.titleSmall)
                            Text(
                                uk.jj.imsafe.data.ShareStatus.link(s, outbox.messages).first,
                                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
                            )
                        }
                    }
                }
            }
            if (s.latitude != null && s.longitude != null) {
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Open in maps", icon = Icons.Rounded.Map, onClick = {
                    openUrl(context, Templates.mapLink(s.latitude, s.longitude))
                })
            }
            s.driveLink?.let { link ->
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Open the photo link", icon = Icons.AutoMirrored.Rounded.OpenInNew, onClick = { openUrl(context, link) })
            }
            val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
            if ((s.linkState == LinkState.FAILED || s.linkState == LinkState.CANCELLED) && s.photoPath != null && File(s.photoPath).exists()) {
                Spacer(Modifier.height(8.dp))
                val fresh = DriveUploadWorker.needsFreshSend(s)
                if (!settings.driveConnected || !settings.drivePhotoLinks) Text(
                    "To send this photo, connect Google Drive and switch on photo links in Settings.",
                    style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, modifier = Modifier.padding(horizontal = 4.dp),
                )
                else SecondaryButton(if (fresh) "Send this photo again" else "Try the upload again", icon = Icons.Rounded.Refresh, onClick = {
                    if (fresh) confirmSend = true else DriveUploadWorker.sendAgain(context, s.id, fresh = false)
                })
            }
            SectionTitle("Texts")
            val msgs = outbox.messages.filter { it.shareId == s.id }.sortedBy { it.createdAt }
            GroupCard {
                if (msgs.isEmpty()) Text("No texts were sent.", modifier = Modifier.padding(16.dp), color = Safety.colors.muted)
                msgs.forEachIndexed { i, m ->
                    if (i > 0) Divider()
                    MessageLine(m, title = m.contactName, subtitle = kindName(m.kind) + " · " + Templates.clock(m.createdAt))
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (confirmSend && s != null) {
        val names = ImSafeApp.graph.contacts.all.reachable().filter { it.getsPhotoAndTaxi }.map { it.firstName }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmSend = false },
            title = { Text("Send this photo again?") },
            text = {
                Text(
                    if (names.isEmpty()) "None of your contacts get photos at the moment."
                    else "It was taken ${whenText(s.createdAt)}. It will be uploaded to your Drive and a link texted to ${names.joinToString(", ")}.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(enabled = names.isNotEmpty(), onClick = {
                    confirmSend = false; DriveUploadWorker.sendAgain(context, s.id, fresh = true)
                }) { Text("Send") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmSend = false }) { Text("Cancel") } },
            containerColor = Safety.colors.card,
        )
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

private fun loadThumb(file: File): ImageBitmap? = try {
    if (!file.exists()) null else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 900) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        val rotation = try { ExifInterface(file.absolutePath).rotationDegrees } catch (_: Exception) { 0 }
        val out = if (bmp != null && rotation != 0) {
            val m = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
            android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } else bmp
        out?.asImageBitmap()
    }
} catch (_: Throwable) {
    null
}
