// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import uk.jj.imsafe.location.LocationAccess
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.system.Permissions
import uk.jj.imsafe.ui.theme.Safety

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Changes every time the screen comes back to the front, so permission states are read again. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

fun Need.icon(): ImageVector = when (this) {
    Need.LOCATION -> Icons.Rounded.LocationOn
    Need.CAMERA -> Icons.Rounded.CameraAlt
    Need.SEND_SMS -> Icons.Rounded.Sms
    Need.RECEIVE_SMS -> Icons.Rounded.MarkChatRead
    Need.NOTIFICATIONS -> Icons.Rounded.Notifications
    Need.CALLS -> Icons.Rounded.Call
    Need.PHONE_STATE -> Icons.Rounded.PhoneInTalk
}

fun uk.jj.imsafe.system.Special.icon(): ImageVector = when (this) {
    uk.jj.imsafe.system.Special.BATTERY -> Icons.Rounded.BatteryChargingFull
    uk.jj.imsafe.system.Special.FULL_SCREEN -> Icons.Rounded.Fullscreen
    uk.jj.imsafe.system.Special.EXACT_ALARMS -> Icons.Rounded.Alarm
}

/** A phone setting row: shows Allowed, or a button that opens the right settings page. */
@Composable
fun SpecialRow(special: uk.jj.imsafe.system.Special, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val ok = remember(tick) { special.ok(context) }
    Row(modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        IconBadge(
            special.icon(),
            tint = if (ok) Safety.colors.ok else MaterialTheme.colorScheme.onSurface,
            background = if (ok) Safety.colors.okSoft else Safety.colors.cardRaised,
            size = 40.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(special.title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(special.why, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            Spacer(Modifier.height(10.dp))
            if (ok) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Check, null, tint = Safety.colors.ok, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Allowed", style = MaterialTheme.typography.labelLarge, color = Safety.colors.ok)
                }
            } else {
                SmallButton("Allow") { special.open(context) }
            }
        }
    }
}

/** One permission with a plain reason and a button that does the right thing on this phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionRow(need: Need, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    var justGranted by remember { mutableStateOf(false) }
    val granted = remember(tick, justGranted) { need.granted(context) }
    val access = remember(tick, justGranted) { if (need == Need.LOCATION) Locator.access(context) else null }
    var asked by rememberSaveable { mutableStateOf(false) }
    var showGuide by rememberSaveable { mutableStateOf(false) }
    val isGranted = granted || (justGranted && need != Need.LOCATION)
    val approximate = access == LocationAccess.APPROXIMATE

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val ok = result[need.permission] == true ||
            (need == Need.LOCATION && result[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        if (ok) {
            justGranted = true
            if (need == Need.SEND_SMS) SmsSender.releaseWaiting(context)
        } else {
            val activity = context.findActivity()
            val rationale = activity?.shouldShowRequestPermissionRationale(need.permission) == true
            // Texts on newer Android are locked for apps from outside the Play Store: no pop-up appears at all.
            if (need.canBeRestricted || (!rationale && asked)) showGuide = true
        }
        asked = true
    }

    Row(modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        IconBadge(
            need.icon(),
            tint = if (isGranted) Safety.colors.ok else if (approximate) Safety.colors.warn else MaterialTheme.colorScheme.onSurface,
            background = if (isGranted) Safety.colors.okSoft else if (approximate) Safety.colors.warnSoft else Safety.colors.cardRaised,
            size = 40.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(need.title, style = MaterialTheme.typography.titleSmall)
                if (!need.required) {
                    Spacer(Modifier.width(8.dp))
                    Pill("Optional", Safety.colors.muted, Safety.colors.cardRaised)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(need.why, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            Spacer(Modifier.height(10.dp))
            if (isGranted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Check, null, tint = Safety.colors.ok, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Allowed", style = MaterialTheme.typography.labelLarge, color = Safety.colors.ok)
                }
            } else {
                if (approximate) {
                    Text("Approximate only", style = MaterialTheme.typography.labelLarge, color = Safety.colors.warn)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Your messages can only say roughly where you are, and a walk can't end by itself when you arrive.",
                        style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SmallButton(if (approximate) "Allow precise" else "Allow") {
                        val perms = if (need == Need.LOCATION)
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                        else arrayOf(need.permission)
                        launcher.launch(perms)
                    }
                    if (asked) SmallButton("Open settings", outlined = true) {
                        if (need.canBeRestricted) showGuide = true
                        else context.startActivity(Permissions.appDetailsIntent(context))
                    }
                }
            }
        }
    }

    if (showGuide) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showGuide = false }, sheetState = sheet, containerColor = Safety.colors.card) {
            if (need.canBeRestricted) RestrictedTextsGuide(onOpen = {
                showGuide = false
                context.startActivity(Permissions.appDetailsIntent(context))
            })
            else SettingsGuide(need, onOpen = {
                showGuide = false
                context.startActivity(Permissions.appDetailsIntent(context))
            })
        }
    }
}

@Composable
fun SmallButton(text: String, outlined: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (outlined) Safety.colors.cardRaised else MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge,
            color = if (outlined) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun GuideStep(number: Int, title: String, body: String, visual: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            if (visual != null) {
                Spacer(Modifier.height(10.dp))
                visual()
            }
        }
    }
}

/** A drawn copy of the phone's App info menu, so people know what they're looking for. */
@Composable
private fun FakeMenu() {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Safety.colors.cardRaised).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("App info", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Box(Modifier.clip(CircleShape).background(Safety.colors.warnSoft).padding(4.dp)) {
                Icon(Icons.Rounded.MoreVert, null, tint = Safety.colors.warn, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Safety.colors.warnSoft).padding(10.dp),
        ) {
            Text("Allow restricted settings", style = MaterialTheme.typography.labelLarge, color = Safety.colors.warn, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun RestrictedTextsGuide(onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding(),
    ) {
        Text("Allow texts in your phone's settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Android locks text permissions for apps that aren't from the Play Store. It's a one-off: unlock it once and ImSafe can text your contacts by itself.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        GuideStep(1, "Open App info", "Tap the button below. It opens ImSafe's page in your phone's settings.")
        GuideStep(2, "Tap ⋮ at the top right", "Choose \"Allow restricted settings\" and confirm with your fingerprint or PIN.") { FakeMenu() }
        GuideStep(3, "Tap Permissions, then SMS", "Choose \"Allow\". On some phones it's called Messages.")
        GuideStep(4, "Come back to ImSafe", "This screen will show Allowed. If \"Allow restricted settings\" isn't in the menu, tap Allow here first so the phone shows it.")
        Spacer(Modifier.height(10.dp))
        PrimaryButton("Open App info", onClick = onOpen)
    }
}

@Composable
private fun SettingsGuide(need: Need, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding()) {
        Text("Turn on ${need.title.lowercase()} in settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "The phone won't ask again from inside ImSafe. You can switch it on yourself in a few seconds.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        GuideStep(1, "Open App info", "Tap the button below.")
        GuideStep(2, "Tap Permissions", "Find ${need.title.lowercase()} in the list.")
        GuideStep(3, "Choose Allow", if (need == Need.LOCATION) "Pick \"Allow only while using the app\" and keep \"Use precise location\" on." else "Then come back to ImSafe.")
        Spacer(Modifier.height(10.dp))
        PrimaryButton("Open App info", onClick = onOpen)
    }
}
