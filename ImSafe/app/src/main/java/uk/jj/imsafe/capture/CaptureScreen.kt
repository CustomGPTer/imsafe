// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.capture

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NoPhotography
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.sms.SmsOutlook
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.QuietButton
import uk.jj.imsafe.ui.components.rememberResumeTick
import uk.jj.imsafe.ui.theme.Safety
import kotlin.math.roundToInt

private val CamBg = Color(0xFF07080A)
private val CamText = Color(0xFFF4F6F8)
private val CamMuted = Color(0xFFB4BCC8)
private val Glass = Color(0x99101418)

@Composable
fun CaptureScreen(vm: CaptureViewModel, kind: ShareKind, onClose: () -> Unit) {
    val shareId by vm.shareId.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(CamBg)) {
        val id = shareId
        if (id == null) Viewfinder(vm, kind, onClose) else SentView(id, kind, onClose)
    }
}

@Composable
private fun Viewfinder(vm: CaptureViewModel, kind: ShareKind, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val tick = rememberResumeTick()
    var camAllowed by remember { mutableStateOf(Need.CAMERA.granted(context)) }
    LaunchedEffect(tick) { camAllowed = Need.CAMERA.granted(context) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { camAllowed = it }
    val loc by vm.loc.collectAsStateWithLifecycle()
    val cam by vm.cam.collectAsStateWithLifecycle()
    val capturing by vm.capturing.collectAsStateWithLifecycle()
    val torch by vm.torch.collectAsStateWithLifecycle()
    val contacts by ImSafeApp.graph.contacts.flow.collectAsStateWithLifecycle()
    val recipients = contacts.contacts.reachable().filter { it.getsPhotoAndTaxi }
    val accent = if (kind == ShareKind.TAXI) Safety.colors.warn else Safety.colors.alert

    if (camAllowed) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                // A new preview (first open, or after the screen was rebuilt) needs the camera connecting again.
                if (view.tag == null) {
                    view.tag = "bound"
                    vm.bind(context, owner, view, kind)
                }
            },
        )
        if (kind == ShareKind.TAXI) PlateGuide()
    } else {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.NoPhotography, null, tint = CamMuted, modifier = Modifier.size(52.dp))
            Spacer(Modifier.height(14.dp))
            Text("The camera isn't allowed", style = MaterialTheme.typography.titleLarge, color = CamText)
            Spacer(Modifier.height(6.dp))
            Text(
                "Allow it to send a photo, or send your location without one.",
                style = MaterialTheme.typography.bodyMedium, color = CamMuted, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Allow camera", onClick = { askCamera.launch(Manifest.permission.CAMERA) })
        }
    }

    // Top: close, what this is, torch.
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(Icons.Rounded.Close, "Close", onClose)
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(CircleShape).background(Glass).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(if (kind == ShareKind.TAXI) "Taxi" else "Photo + location", style = MaterialTheme.typography.labelLarge, color = CamText)
        }
        Spacer(Modifier.weight(1f))
        if (camAllowed && cam == CamState.Ready && vm.hasTorch) {
            RoundIcon(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "Torch off" else "Torch on") { vm.toggleTorch() }
        } else Spacer(Modifier.size(46.dp))
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 66.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LocationChip(loc)
    }

    // Bottom: who it goes to, the shutter, and a no-photo option.
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 18.dp),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (recipients.isEmpty()) {
            Column(
                Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Glass).padding(18.dp),
            ) {
                Text("No one to send it to", style = MaterialTheme.typography.titleMedium, color = CamText)
                Spacer(Modifier.height(4.dp))
                Text("Add a contact first, so ImSafe knows who to tell.", style = MaterialTheme.typography.bodyMedium, color = CamMuted)
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Add a contact", onClick = {
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_ROUTE, "contacts")
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    onClose()
                })
            }
            return@Column
        }
        Text(
            "Sends straight away to " + names(recipients.map { it.firstName }),
            style = MaterialTheme.typography.bodyMedium, color = CamText,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp).clip(CircleShape).background(Glass).padding(horizontal = 14.dp, vertical = 7.dp),
        )
        Spacer(Modifier.height(18.dp))
        if (camAllowed) {
            Shutter(
                accent = accent,
                busy = capturing,
                enabled = cam != CamState.Starting,
                onClick = { vm.shoot(context, kind) },
            )
            (cam as? CamState.Failed)?.let {
                Spacer(Modifier.height(8.dp))
                Text("${it.reason}. Your location can still be sent.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.warn)
            }
        }
        Spacer(Modifier.height(6.dp))
        QuietButton(
            if (camAllowed) "Send location only" else "Send my location now",
            onClick = { vm.sendWithoutPhoto(context, kind) },
            color = CamText,
        )
    }
}

private fun names(list: List<String>): String = when (list.size) {
    0 -> "no one"
    1 -> list[0]
    2 -> "${list[0]} and ${list[1]}"
    else -> list.dropLast(1).joinToString(", ") + " and " + list.last()
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Glass).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = CamText) }
}

@Composable
private fun LocationChip(loc: LocState) {
    val (icon, text, tint) = when (loc) {
        LocState.Looking -> Triple(Icons.Rounded.LocationOn, "Finding your location…", CamMuted)
        is LocState.Found -> {
            val acc = loc.fix.accuracyMetres?.roundToInt()
            val old = (loc.fix.ageMillis() / 60_000L).toInt()
            when {
                old >= 2 -> Triple(Icons.Rounded.LocationOn, "Last known place, from $old min ago", Safety.colors.warn)
                acc != null && acc > 100 -> Triple(Icons.Rounded.LocationOn, "Rough location, within $acc m", Safety.colors.warn)
                else -> Triple(Icons.Rounded.LocationOn, if (acc != null) "Location found, within $acc m" else "Location found", Safety.colors.ok)
            }
        }
        LocState.NotFound -> Triple(Icons.Rounded.LocationOff, "No location yet - ImSafe keeps looking", Safety.colors.warn)
        LocState.NoPermission -> Triple(Icons.Rounded.LocationOff, "Location isn't allowed", Safety.colors.alert)
    }
    Row(
        Modifier.clip(CircleShape).background(Glass).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loc == LocState.Looking) CircularProgressIndicator(Modifier.size(14.dp), color = CamMuted, strokeWidth = 2.dp)
        else Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = CamText)
    }
}

@Composable
private fun PlateGuide() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.fillMaxWidth(0.78f).aspectRatio(3.6f)) {
                val r = CornerRadius(14.dp.toPx())
                drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = r)
                drawRoundRect(Color(0xFFFFB224), cornerRadius = r, style = Stroke(width = 3.dp.toPx()))
                // Corner ticks to help line the plate up.
                val l = 18.dp.toPx()
                val w = size.width
                val h = size.height
                listOf(Offset(0f, h / 2), Offset(w, h / 2)).forEach {
                    drawLine(Color(0xFFFFB224), Offset(it.x - l / 2, it.y), Offset(it.x + l / 2, it.y), strokeWidth = 2.dp.toPx())
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Fit the number plate in the box",
                style = MaterialTheme.typography.labelLarge, color = CamText,
                modifier = Modifier.clip(CircleShape).background(Glass).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun Shutter(accent: Color, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val pressed by animateFloatAsState(if (busy) 0.86f else 1f, tween(120), label = "shutter")
    Box(
        Modifier
            .size(88.dp)
            .scale(pressed)
            .clip(CircleShape)
            .border(5.dp, Color.White, CircleShape)
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .semantics { contentDescription = "Take photo and send" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(if (enabled) accent else accent.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
        }
    }
}

private fun OutgoingSms.label(): Pair<String, Int> = when (state) {
    SmsState.QUEUED -> "Waiting to send" to 1
    SmsState.SENDING -> "Sending…" to 1
    SmsState.SENT -> "Sent" to 2
    SmsState.DELIVERED -> "Delivered" to 2
    SmsState.FAILED -> if (SmsSender.outlook(this, System.currentTimeMillis()) == SmsOutlook.RETRYING) ((lastError ?: "Didn't go") + " - trying again") to 0
        else ((lastError ?: "Didn't go") + " - stopped trying") to -1
    SmsState.CANCELLED -> (lastError ?: "Not sent") to 0
    SmsState.NO_PERMISSION -> "Texts aren't allowed yet" to -1
    SmsState.TEST -> "Test mode - not really sent" to 2
}

@Composable
private fun SentView(shareId: String, kind: ShareKind, onClose: () -> Unit) {
    val shares by ImSafeApp.graph.shares.flow.collectAsStateWithLifecycle()
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val share = shares.shares.firstOrNull { it.id == shareId }
    val mainKind = if (kind == ShareKind.TAXI) SmsKind.TAXI else SmsKind.PHOTO
    val main = outbox.messages.filter { it.shareId == shareId && it.kind == mainKind }
    val allGone = main.isNotEmpty() && main.all { it.state == SmsState.SENT || it.state == SmsState.DELIVERED }
    val blocked = main.any { it.state == SmsState.NO_PERMISSION }
    val trouble = main.any { it.state == SmsState.FAILED }
    val test = main.isNotEmpty() && main.all { it.state == SmsState.TEST }
    val now = System.currentTimeMillis()
    val failed = main.filter { it.state == SmsState.FAILED }
    val gaveUp = trouble && failed.none { SmsSender.outlook(it, now) == SmsOutlook.RETRYING }
    val noSignal = failed.any { it.lastError?.contains("signal", ignoreCase = true) == true }
    val stopped = main.isNotEmpty() && main.all { it.state == SmsState.CANCELLED }
    val located = share != null && uk.jj.imsafe.data.ShareStatus.locationReached(share, outbox.messages)
    val old = share?.let { uk.jj.imsafe.data.ShareStatus.oldMinutes(it) }

    val (icon, title, tint) = when {
        main.isEmpty() -> Triple(null, "Getting ready…", CamText)
        test -> Triple(Icons.Rounded.CheckCircle, "Test mode: not sent", Safety.colors.warn)
        allGone -> Triple(Icons.Rounded.CheckCircle, "Sent to " + (if (main.size == 1) main[0].contactName.substringBefore(' ') else "${main.size} contacts"), Safety.colors.ok)
        blocked -> Triple(Icons.Rounded.ErrorOutline, "Texts aren't allowed", Safety.colors.alert)
        stopped -> Triple(Icons.Rounded.ErrorOutline, "Not sent", Safety.colors.warn)
        gaveUp -> Triple(Icons.Rounded.ErrorOutline, "It didn't send", Safety.colors.alert)
        trouble -> Triple(Icons.Rounded.Schedule, if (noSignal) "Waiting for signal" else "Not sent yet", Safety.colors.warn)
        else -> Triple(null, "Sending…", CamText)
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(56.dp))
        Box(Modifier.size(104.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            if (icon == null) CircularProgressIndicator(Modifier.size(44.dp), color = CamText, strokeWidth = 3.dp)
            else Icon(icon, null, tint = tint, modifier = Modifier.size(58.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = CamText, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                test -> "This is what your contacts would get. Nothing was really sent, because test mode is on."
                blocked -> "Your message is saved. Allow texts in ImSafe's settings and it will go straight away."
                stopped -> "The people it was for no longer get these messages."
                gaveUp -> "ImSafe has stopped trying. Try again from History, or let someone know another way."
                trouble -> "ImSafe will keep trying by itself. You don't need to stay on this screen."
                allGone && located && old != null -> "They have the last place your phone knew, from $old min earlier."
                allGone && located -> "They have your location" + (if (kind == ShareKind.TAXI) " and know you're in a taxi." else ".")
                allGone && share?.latitude != null -> "Your location was found late, so it's going in a second text."
                allGone && share?.locationSearchEnded == true -> "Your location couldn't be found, so they don't have it. Tell them where you are if you can."
                allGone -> "They've had your message, but not your location yet. ImSafe is still looking."
                else -> "This only takes a moment."
            },
            style = MaterialTheme.typography.bodyMedium, color = CamMuted, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFF151A21)).padding(vertical = 6.dp)) {
            main.forEach { m ->
                val (label, level) = m.label()
                val color = when (level) {
                    2 -> Safety.colors.ok
                    1 -> CamMuted
                    0 -> Safety.colors.warn
                    else -> Safety.colors.alert
                }
                StatusLine(m.contactName, label, color)
            }
            share?.let { s ->
                val found = s.latitude != null
                val within = s.accuracyMetres?.let { "Within ${it.roundToInt()} m" } ?: "Found"
                StatusLine(
                    "Location",
                    when {
                        test && found -> within
                        found && old != null -> "$within, $old min old"
                        found && !located && !s.locationInText -> "$within, sending"
                        found -> within
                        s.locationSearchEnded -> "Not found"
                        else -> "Still looking"
                    },
                    if (found && old == null && (located || test)) Safety.colors.ok else Safety.colors.warn,
                )
                if (kind == ShareKind.TAXI && ImSafeApp.graph.settings.value.plateReader && s.photoPath != null) {
                    StatusLine("Plate", s.plate ?: "Couldn't read it", if (s.plate != null) Safety.colors.ok else CamMuted)
                }
                if (s.linkState != LinkState.NOT_USED) {
                    val (text, tone) = uk.jj.imsafe.data.ShareStatus.link(s, outbox.messages)
                    val c = when (tone) {
                        uk.jj.imsafe.data.Tone.GOOD -> Safety.colors.ok
                        uk.jj.imsafe.data.Tone.WAITING -> CamMuted
                        uk.jj.imsafe.data.Tone.WARN -> Safety.colors.warn
                        uk.jj.imsafe.data.Tone.BAD -> Safety.colors.alert
                    }
                    StatusLine("Photo", text, c, if (tone == uk.jj.imsafe.data.Tone.GOOD) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Done", onClick = onClose)
        Spacer(Modifier.height(16.dp))
        if (kind == ShareKind.TAXI) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocalTaxi, null, tint = CamMuted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Text them when you arrive.", style = MaterialTheme.typography.bodySmall, color = CamMuted)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StatusLine(name: String, status: String, color: Color, icon: ImageVector? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = CamMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(name, style = MaterialTheme.typography.titleSmall, color = CamText, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(status, style = MaterialTheme.typography.labelMedium, color = color, textAlign = TextAlign.End)
    }
}
