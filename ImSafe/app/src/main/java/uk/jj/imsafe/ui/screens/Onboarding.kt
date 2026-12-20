// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.MAX_CONTACTS
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.ui.components.Avatar
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.Mark
import uk.jj.imsafe.ui.components.NewPinEntry
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.PermissionRow
import uk.jj.imsafe.ui.components.Pill
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.QuietButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.theme.Safety

private enum class Step { WELCOME, SAFETY, NAME, PIN, PERMISSIONS, CONTACTS, DRIVE, DONE }

@Composable
fun OnboardingScreen(inviteId: String?, onInviteShown: () -> Unit, onAddContact: () -> Unit, onFinished: () -> Unit) {
    val graph = ImSafeApp.graph
    var inviting by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(inviteId) {
        if (inviteId != null) {
            inviting = inviteId
            onInviteShown()
        }
    }
    var stepName by rememberSaveable { mutableStateOf(Step.WELCOME.name) }
    val step = Step.valueOf(stepName)
    fun go(s: Step) { stepName = s.name }
    val back: (() -> Unit)? = if (step.ordinal > 0 && step != Step.DONE) ({ go(Step.entries[step.ordinal - 1]) }) else null
    BackHandler(enabled = back != null) { back?.invoke() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        if (step != Step.WELCOME && step != Step.DONE) {
            val progress by animateFloatAsState(step.ordinal / (Step.entries.size - 2f), label = "progress")
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { back?.invoke() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Safety.colors.card)) {
                    Box(Modifier.fillMaxWidth(progress).height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                }
                Spacer(Modifier.width(20.dp))
            }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "onboarding",
        ) { s ->
            when (s) {
                Step.WELCOME -> Welcome { go(Step.SAFETY) }
                Step.SAFETY -> SafetyStep { graph.settings.update { it.copy(safetyAcknowledged = true) }; go(Step.NAME) }
                Step.NAME -> NameStep { name -> graph.settings.update { it.copy(userName = name) }; go(Step.PIN) }
                Step.PIN -> PinStep(alreadySet = graph.pin.isSet) { pin ->
                    if (pin != null) graph.pin.set(pin)
                    go(Step.PERMISSIONS)
                }
                Step.PERMISSIONS -> PermissionsStep { go(Step.CONTACTS) }
                Step.CONTACTS -> ContactsStep(onAddContact = onAddContact, onInvite = { inviting = it }) { go(Step.DRIVE) }
                Step.DRIVE -> DriveStep { go(Step.DONE) }
                Step.DONE -> DoneStep {
                    graph.settings.update { it.copy(onboardingDone = true) }
                    onFinished()
                }
            }
        }
    }
    inviting?.let { id ->
        val c = graph.contacts.get(id)
        if (c == null) inviting = null else InviteSheet(c, onDone = { inviting = null })
    }
}

@Composable
private fun StepPage(
    title: String,
    body: String?,
    primary: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Spacer(Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.headlineLarge)
            if (body != null) {
                Spacer(Modifier.height(10.dp))
                Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(22.dp))
            content()
            Spacer(Modifier.height(18.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 14.dp).navigationBarsPadding()) {
            PrimaryButton(primary, onClick = onPrimary, enabled = primaryEnabled)
            if (secondary != null && onSecondary != null) {
                Spacer(Modifier.height(4.dp))
                QuietButton(secondary, onClick = onSecondary, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String, tint: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(36.dp))
            Mark(size = 72.dp, shieldColor = MaterialTheme.colorScheme.onBackground, pinColor = Safety.colors.alert)
            Spacer(Modifier.height(24.dp))
            Text("Welcome to ImSafe", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(10.dp))
            Text(
                "In one press, the people you trust know where you are. Set up takes about two minutes.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(26.dp))
            Feature(Icons.Rounded.CameraAlt, "Photo + location", "Take a picture and it's sent straight away with a map of where you are.", Safety.colors.alert)
            Feature(Icons.Rounded.LocalTaxi, "Taxi", "Snap the number plate before you get in. ImSafe can read the plate for you.", Safety.colors.warn)
            Feature(Icons.AutoMirrored.Rounded.DirectionsWalk, "Walk me home", "A timer that asks if you're OK, then texts and rings your contacts if you don't answer.", Color(0xFF2F80ED))
            Feature(Icons.Rounded.Group, "Your people", "Up to five contacts. They don't need the app - everything arrives as a normal text.", Safety.colors.ok)
            Spacer(Modifier.height(10.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 14.dp).navigationBarsPadding()) {
            PrimaryButton("Get started", onClick = onNext)
        }
    }
}

@Composable
private fun SafetyStep(onNext: () -> Unit) {
    var ticked by rememberSaveable { mutableStateOf(false) }
    StepPage(
        "Before you start",
        "ImSafe is there to help the people you choose look out for you. Please read these three points.",
        primary = "Continue", onPrimary = onNext, primaryEnabled = ticked,
    ) {
        Feature(Icons.Rounded.Phone, "Not an emergency service", "ImSafe tells your contacts, not the police or ambulance. If you're in danger, call 999.", Safety.colors.alert)
        Feature(Icons.Rounded.SignalCellularAlt, "Needs signal and battery", "Texts wait until you have signal. A flat or switched-off phone can't send anything.", Safety.colors.warn)
        Feature(Icons.Rounded.WarningAmber, "Can't speak on a 999 call?", "Dial 999, listen, then press 55 when asked. This is the police Silent Solution.", Safety.colors.warn)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Safety.colors.card)
                .toggleable(value = ticked, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { ticked = it })
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = ticked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
            Text("I understand", style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun NameStep(onNext: (String) -> Unit) {
    val current = ImSafeApp.graph.settings.value.userName
    var name by rememberSaveable { mutableStateOf(current) }
    StepPage(
        "What should we call you?",
        "This is how your messages start, so use the name your contacts know you by.",
        primary = "Next", onPrimary = { onNext(name.trim()) }, primaryEnabled = name.isNotBlank(),
    ) {
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(30) },
            label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Safety.colors.card, focusedContainerColor = Safety.colors.card),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        )
        Spacer(Modifier.height(16.dp))
        val shown = name.trim().ifBlank { "Your name" }
        Text("Your contacts will see", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Safety.colors.card).padding(14.dp)) {
            Text("ImSafe: $shown sent you their location at 22:41. Location: https://maps.google.com/?q=…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PinStep(alreadySet: Boolean, onDone: (String?) -> Unit) {
    var change by rememberSaveable { mutableStateOf(!alreadySet) }
    if (!change) {
        StepPage(
            "Your PIN is set", "You chose a PIN earlier. Keep it, or choose a new one.",
            primary = "Keep my PIN", onPrimary = { onDone(null) },
            secondary = "Choose a new PIN", onSecondary = { change = true },
        )
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Your PIN proves it's really you when you switch off an alert. Choose one you won't forget, and don't share it.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        NewPinEntry(onSet = { onDone(it) })
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun PermissionsStep(onNext: () -> Unit) {
    val context = LocalContext.current
    val tick = uk.jj.imsafe.ui.components.rememberResumeTick()
    val missing = androidx.compose.runtime.remember(tick) { Need.entries.filter { it.required && !it.granted(context) } }
    StepPage(
        "A few permissions",
        "Each one has a plain reason. ImSafe only uses them when you send something.",
        primary = if (missing.isEmpty()) "Next" else "Carry on for now",
        onPrimary = onNext,
    ) {
        GroupCard {
            Need.entries.forEachIndexed { i, n ->
                if (i > 0) Divider()
                PermissionRow(n)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("For walks and alerts", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        GroupCard {
            uk.jj.imsafe.system.Special.entries.forEachIndexed { i, sp ->
                if (i > 0) Divider()
                uk.jj.imsafe.ui.components.SpecialRow(sp)
            }
        }
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Notice(
                Icons.Rounded.WarningAmber, "Some are still off",
                "ImSafe needs " + missing.joinToString(" and ") { it.title.lowercase() } +
                    " to work properly. You can carry on and fix this later in Settings.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
        }
    }
}

@Composable
private fun ContactsStep(onAddContact: () -> Unit, onInvite: (String) -> Unit, onNext: () -> Unit) {
    val list by ImSafeApp.graph.contacts.flow.collectAsStateWithLifecycle()
    StepPage(
        "Who should know?",
        "Add the people you'd want to hear from you. They get a text invite and reply YES to accept.",
        primary = if (list.contacts.isEmpty()) "Skip for now" else "Next",
        onPrimary = onNext,
    ) {
        if (list.contacts.isNotEmpty()) {
            GroupCard {
                list.contacts.forEachIndexed { i, c ->
                    if (i > 0) Divider()
                    val (label, fg, bg) = statusLabel(c)
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.initials, color = fg)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Pill(label, fg, bg)
                        }
                        if (c.status == uk.jj.imsafe.data.ContactStatus.NOT_INVITED) {
                            uk.jj.imsafe.ui.components.SmallButton("Invite") { onInvite(c.id) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        } else {
            Notice(
                Icons.Rounded.Group, "No one added yet",
                "You can skip this, but ImSafe can't let anyone know until you add someone.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
            Spacer(Modifier.height(14.dp))
        }
        if (list.contacts.size < MAX_CONTACTS) {
            SecondaryButton(if (list.contacts.isEmpty()) "Add your first contact" else "Add another", onClick = onAddContact)
        }
    }
}

@Composable
private fun DriveStep(onNext: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val drive = rememberDriveConnector()
    StepPage(
        "Send photos as links",
        "Picture messages often fail. With Google Drive, each photo is uploaded and your contacts get a link that always opens. ImSafe can only see the photos it puts there.",
        primary = if (settings.driveConnected) "Next" else "Not now",
        onPrimary = onNext,
    ) {
        if (settings.driveConnected) {
            Notice(
                Icons.Rounded.CheckCircle, "Google Drive connected",
                "Photos will go to the \"ImSafe photos\" folder in ${settings.driveEmail ?: "your Drive"}.",
                tint = Safety.colors.ok, background = Safety.colors.okSoft,
            )
        } else {
            PrimaryButton("Connect Google Drive", icon = Icons.Rounded.CloudUpload, busy = drive.busy, onClick = drive.connect)
            drive.error?.let {
                Spacer(Modifier.height(12.dp))
                Notice(Icons.Rounded.WarningAmber, "Couldn't connect", "$it. You can try again later in Settings.", tint = Safety.colors.alert, background = Safety.colors.alertSoft)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Without Drive your contacts still get your location, just not the photo.",
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
            )
        }
    }
}

@Composable
private fun DoneStep(onFinish: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(Safety.colors.okSoft), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok, modifier = Modifier.size(54.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text("You're all set", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(10.dp))
            Text(
                "Start Walk me home on your way back, or press Photo or Taxi whenever you want someone to know where you are.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 14.dp).navigationBarsPadding()) {
            PrimaryButton("Go to ImSafe", onClick = onFinish)
        }
    }
}
