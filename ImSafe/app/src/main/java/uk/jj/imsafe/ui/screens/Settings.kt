// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import androidx.compose.material.icons.rounded.Code
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import uk.jj.imsafe.BuildConfig
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.MessageWording
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.data.Wording
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.NewPinEntry
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.Panel
import uk.jj.imsafe.ui.components.PermissionRow
import uk.jj.imsafe.ui.components.PinDots
import uk.jj.imsafe.ui.components.PinPad
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.components.rememberResumeTick
import uk.jj.imsafe.ui.theme.Safety

@Composable
internal fun SettingsPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = { TopBar(title, onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).imePadding()) {
            content()
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val contacts by ImSafeApp.graph.contacts.flow.collectAsStateWithLifecycle()
    val tick = rememberResumeTick()
    val missing = remember(tick) { uk.jj.imsafe.system.Permissions.missingRequired(context).size }
    val approximate = remember(tick) { Locator.access(context) == uk.jj.imsafe.location.LocationAccess.APPROXIMATE }
    val repo = ImSafeApp.graph.settings

    SettingsPage("Settings", onBack) {
        SectionTitle("You")
        GroupCard {
            SettingRow("Your name", "How your messages start.", icon = Icons.Rounded.Person, value = settings.userName.ifBlank { "Not set" }, onClick = { onNavigate("settings/name") })
            Divider()
            SettingRow("PIN", "Used to cancel alerts. Change it here.", icon = Icons.Rounded.Lock, onClick = { onNavigate("settings/pin") })
        }
        SectionTitle("People")
        GroupCard {
            SettingRow(
                "Contacts", "Who hears from you, and in what order.", icon = Icons.Rounded.Group,
                value = "${contacts.contacts.size}", onClick = { onNavigate("contacts") },
            )
        }
        SectionTitle("Walk me home")
        GroupCard {
            SettingRow("Walk and alert settings", "Check length, alarm, repeat texts, calls, and extra checks.", icon = Icons.AutoMirrored.Rounded.DirectionsWalk, onClick = { onNavigate("settings/walk") })
            Divider()
            SettingRow("Saved places", "Home and other places you walk to.", icon = Icons.Rounded.Home, value = "${settings.places.size}", onClick = { onNavigate("settings/places") })
            Divider()
            SettingRow(
                "Danger PIN", if (settings.dangerPinClash) "Switched off, because it was the same as your PIN. Set a new one."
                else if (ImSafeApp.graph.duressPin.isSet) "On. Looks like a cancel, but sends a hidden alert." else "Off. A second PIN for when someone makes you cancel.",
                icon = Icons.Rounded.Lock, onClick = { onNavigate("settings/danger") },
            )
        }
        SectionTitle("Safety tools")
        GroupCard {
            SettingRow(
                "Panic triggers",
                listOfNotNull(
                    "Shake".takeIf { settings.shakeTrigger }, "Power button".takeIf { settings.powerTrigger },
                ).joinToString(", ").ifEmpty { "Off. Shake or press the side button to raise the alarm." },
                icon = Icons.Rounded.Vibration, onClick = { onNavigate("settings/panic") },
            )
            Divider()
            SettingRow("Siren", "A loud alarm with a flashing light.", icon = Icons.Rounded.Campaign, onClick = { onNavigate("settings/siren") })
            Divider()
            SettingRow("Fake call", "A pretend call from \"${settings.fakeCallerName}\" to give you a reason to leave.", icon = Icons.Rounded.Phone, onClick = { onNavigate("fakecall") })
        }
        SectionTitle("Photo and taxi")
        GroupCard {
            SettingRow(
                "Read number plates", "In taxi mode, read the plate on the phone and put it in the text.",
                icon = Icons.Rounded.LocalTaxi,
                checked = settings.plateReader, onCheckedChange = { v -> repo.update { it.copy(plateReader = v) } },
            )
            Divider()
            SettingRow(
                "Google Drive", if (settings.driveConnected) "Connected. Photos are sent as links." else "Not connected. Contacts get your location but not photos.",
                icon = Icons.Rounded.CloudUpload, onClick = { onNavigate("drive") },
            )
        }
        SectionTitle("Messages")
        GroupCard {
            SettingRow("Message wording", "See and change exactly what your contacts get.", icon = Icons.Rounded.EditNote, onClick = { onNavigate("settings/wording") })
            Divider()
            SettingRow("History", "Everything ImSafe has sent, and whether it arrived.", icon = Icons.Rounded.History, onClick = { onNavigate("history") })
        }
        SectionTitle("Phone")
        GroupCard {
            SettingRow(
                "Permissions", when {
                    missing > 0 -> "$missing still need allowing."
                    approximate -> "Allowed, but your location is only approximate."
                    else -> "Everything ImSafe needs is allowed."
                },
                icon = Icons.Rounded.Security, onClick = { onNavigate("permissions") },
            )
            Divider()
            SettingRow(
                "Appearance", when (settings.theme) {
                    ThemeChoice.DARK -> "Dark"
                    ThemeChoice.LIGHT -> "Light"
                    ThemeChoice.SYSTEM -> "Same as the phone"
                },
                icon = Icons.Rounded.Contrast, onClick = { onNavigate("settings/appearance") },
            )
            Divider()
            SettingRow("Widgets and tile", "Home-screen widgets and the quick settings tile.", icon = Icons.Rounded.Widgets, onClick = { onNavigate("settings/shortcuts") })
        }
        SectionTitle("Help")
        GroupCard {
            SettingRow("How ImSafe works", "Short guides to every part of the app.", icon = Icons.AutoMirrored.Rounded.HelpOutline, onClick = { onNavigate("help") })
            Divider()
            SettingRow(
                "Test mode", if (settings.testMode()) "On. Nothing is really sent." else "Practise without texting or ringing anyone.",
                icon = Icons.Rounded.Science, onClick = { onNavigate("settings/test") },
            )
            Divider()
            SettingRow("What ImSafe can't do", "Please read this once.", icon = Icons.Rounded.Shield, onClick = { onNavigate("help/limits") })
            Divider()
            SettingRow("About", "Version ${BuildConfig.VERSION_NAME}, privacy and licences.", icon = Icons.Rounded.Info, onClick = { onNavigate("about") })
        }
        SectionTitle("Advanced")
        GroupCard {
            SettingRow("Advanced", "Lone working for people who work alone. Most people won't need this.", icon = Icons.Rounded.Tune, onClick = { onNavigate("settings/advanced") })
        }
    }
}

@Composable
fun NameScreen(onBack: () -> Unit) {
    val repo = ImSafeApp.graph.settings
    var name by rememberSaveable { mutableStateOf(repo.value.userName) }
    SettingsPage("Your name", onBack) {
        Text(
            "This is how your messages start, so use the name your contacts know you by.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(30) }, label = { Text("Your name") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Safety.colors.card, focusedContainerColor = Safety.colors.card),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Save", enabled = name.isNotBlank(), onClick = {
            repo.update { it.copy(userName = name.trim()) }; onBack()
        })
    }
}

@Composable
fun ChangePinScreen(onBack: () -> Unit) {
    val pin = ImSafeApp.graph.pin
    var verified by rememberSaveable { mutableStateOf(!pin.isSet) }
    var done by rememberSaveable { mutableStateOf(false) }
    SettingsPage("PIN", onBack) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                done -> {
                    Spacer(Modifier.height(40.dp))
                    Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("PIN changed", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton("Done", onClick = onBack)
                }
                !verified -> CurrentPinEntry("So nobody else can change it.", onOk = { verified = true })
                else -> {
                    Spacer(Modifier.height(10.dp))
                    NewPinEntry(save = { if (ImSafeApp.graph.setPin(it)) null else PIN_TAKEN }, onSaved = { done = true })
                }
            }
        }
    }
}

@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Appearance", onBack) {
        SectionTitle("Theme")
        GroupCard {
            listOf(
                Triple(ThemeChoice.DARK, "Dark", "Easiest on the eyes at night, and the clearest in a hurry."),
                Triple(ThemeChoice.LIGHT, "Light", "Bright and clear in daylight."),
                Triple(ThemeChoice.SYSTEM, "Same as the phone", "Follows your phone's dark mode setting."),
            ).forEachIndexed { i, (choice, title, text) ->
                if (i > 0) Divider()
                Row(
                    Modifier.fillMaxWidth().clickable { repo.update { it.copy(theme = choice) } }.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(text, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                    }
                    RadioButton(
                        selected = settings.theme == choice, onClick = { repo.update { it.copy(theme = choice) } },
                        colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        SectionTitle("Opening")
        GroupCard {
            SettingRow(
                "Opening animation", "The short shield animation when ImSafe opens. Turn off to go straight to Home.",
                icon = Icons.Rounded.AutoAwesome,
                checked = settings.openingAnimation, onCheckedChange = { v -> repo.update { it.copy(openingAnimation = v) } },
            )
        }
    }
}

@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val locOff = remember(tick) { Locator.hasPermission(context) && !Locator.locationSwitchedOn(context) }
    SettingsPage("Permissions", onBack) {
        Text(
            "What ImSafe is allowed to do, and why. Tap Allow on anything that's off.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (locOff) {
            Spacer(Modifier.height(14.dp))
            Notice(
                Icons.Rounded.LocationOff, "Location is switched off on this phone",
                "ImSafe is allowed to use it, but the phone's Location switch is off.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
                action = "Turn it on", onAction = {
                    context.startActivity(Intent(AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
            )
        }
        Spacer(Modifier.height(14.dp))
        GroupCard {
            Need.entries.forEachIndexed { i, n ->
                if (i > 0) Divider()
                PermissionRow(n)
            }
        }
        SectionTitle("For walks and alerts")
        GroupCard {
            uk.jj.imsafe.system.Special.entries.forEachIndexed { i, sp ->
                if (i > 0) Divider()
                uk.jj.imsafe.ui.components.SpecialRow(sp)
            }
        }
    }
}

/** Shows how loud the check will be, warns if it can't be heard, and lets the user hear it. */
@Composable
private fun AlarmVolumeRow() {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    var playing by remember { mutableStateOf(false) }
    val volume = remember(tick, playing) { uk.jj.imsafe.system.AlarmVolume.percent(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text("Alarm volume is $volume%", style = MaterialTheme.typography.titleSmall, color = if (volume < 40) Safety.colors.warn else MaterialTheme.colorScheme.onSurface)
        Text(
            when {
                volume == 0 -> "You won't hear \"Are you OK?\", only feel it. Turn your phone's alarm volume up."
                volume < 40 -> "That's quiet. You may not hear \"Are you OK?\" in a bag or pocket."
                else -> "Set by your phone's alarm volume, not its ringer."
            },
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            uk.jj.imsafe.ui.components.SmallButton(if (playing) "Playing…" else "Hear it") {
                if (!playing) {
                    playing = true
                    scope.launch {
                        try {
                            uk.jj.imsafe.system.AlarmVolume.preview(context)
                        } finally {
                            playing = false
                        }
                    }
                }
            }
            uk.jj.imsafe.ui.components.SmallButton("Change volume", outlined = true) { uk.jj.imsafe.system.AlarmVolume.open(context) }
        }
    }
}

@Composable
fun WalkSettingsScreen(onBack: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Walk and alerts", onBack) {
        SectionTitle("The \"Are you OK?\" check")
        GroupCard {
            ChoiceRow("How long you have to answer", listOf(30 to "30 s", 60 to "1 min", 120 to "2 min"), settings.checkSeconds) { v -> repo.update { it.copy(checkSeconds = v) } }
            Divider()
            SettingRow(
                "Alarm sound", "Plays at your phone's alarm volume, with vibration. Turn off for vibration only.",
                checked = settings.checkAlarm == uk.jj.imsafe.data.CheckAlarm.SOUND_AND_VIBRATE,
                onCheckedChange = { on -> repo.update { it.copy(checkAlarm = if (on) uk.jj.imsafe.data.CheckAlarm.SOUND_AND_VIBRATE else uk.jj.imsafe.data.CheckAlarm.VIBRATE_ONLY) } },
            )
            if (settings.checkAlarm == uk.jj.imsafe.data.CheckAlarm.SOUND_AND_VIBRATE) {
                Divider()
                AlarmVolumeRow()
            }
            Divider()
            SettingRow(
                "Fingerprint to answer", "Use your fingerprint instead of your PIN. Off by default, because a fingerprint can be forced.",
                checked = settings.fingerprintCancel, onCheckedChange = { v -> repo.update { it.copy(fingerprintCancel = v) } },
            )
        }
        SectionTitle("Alerts")
        GroupCard {
            ChoiceRow("Send your location again every", listOf(2 to "2 min", 5 to "5 min", 10 to "10 min"), settings.repeatMinutes) { v -> repo.update { it.copy(repeatMinutes = v) } }
            Divider()
            SettingRow(
                "Ring contacts", "Ring each contact in turn for the first three rounds of an alert.",
                checked = settings.callDuringAlert, onCheckedChange = { v -> repo.update { it.copy(callDuringAlert = v) } },
            )
            Divider()
            SettingRow(
                "Speaker on", "Alert calls start on speaker, so your contact can hear what's around you.",
                checked = settings.speakerOnCalls, enabled = settings.callDuringAlert, onCheckedChange = { v -> repo.update { it.copy(speakerOnCalls = v) } },
            )
        }
        SectionTitle("Walking")
        GroupCard {
            ChoiceRow("Walking speed", uk.jj.imsafe.data.WalkSpeed.entries.map { it to it.label }, settings.walkSpeed) { v -> repo.update { it.copy(walkSpeed = v) } }
            Divider()
            ChoiceRow("Extra time added for stops", listOf(0 to "None", 5 to "5 min", 10 to "10 min", 15 to "15 min"), settings.extraMinutes) { v -> repo.update { it.copy(extraMinutes = v) } }
            Divider()
            SettingRow(
                "Battery low text", "When your battery reaches 10% on a walk, your contacts get your last location once.",
                checked = settings.batterySend, onCheckedChange = { v -> repo.update { it.copy(batterySend = v) } },
            )
        }
        SectionTitle("Extra checks")
        GroupCard {
            SettingRow(
                "Stopped moving", "Ask if you're OK when you haven't moved for a while during a walk, or your phone loses its location for that long.",
                checked = settings.stoppedCheck, onCheckedChange = { v -> repo.update { it.copy(stoppedCheck = v) } },
            )
            if (settings.stoppedCheck) {
                ChoiceRow("After", listOf(3 to "3 min", 5 to "5 min", 10 to "10 min"), settings.stoppedMinutes) { v -> repo.update { it.copy(stoppedMinutes = v) } }
            }
            Divider()
            SettingRow(
                "Off route", "Ask if you're OK when you're well away from the straight line to where you're going.",
                checked = settings.offRouteCheck, onCheckedChange = { v -> repo.update { it.copy(offRouteCheck = v) } },
            )
            if (settings.offRouteCheck) {
                ChoiceRow("More than", listOf(200 to "200 m", 300 to "300 m", 500 to "500 m"), settings.offRouteMetres) { v -> repo.update { it.copy(offRouteMetres = v) } }
            }
        }
    }
}

@Composable
internal fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                val on = value == selected
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Safety.colors.cardRaised)
                        .clickable { onSelect(value) }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
fun DangerPinScreen(onBack: () -> Unit) {
    val graph = ImSafeApp.graph
    var isSet by remember { mutableStateOf(graph.duressPin.isSet) }
    // What the user asked for, held until they've shown it's really them.
    var asked by remember { mutableStateOf<DangerChange?>(null) }
    var verified by remember { mutableStateOf(false) }
    val settings by graph.settings.flow.collectAsStateWithLifecycle()
    SettingsPage("Danger PIN", onBack) {
        val change = asked
        if (change != null && !verified) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CurrentPinEntry("So nobody else can change your danger PIN.", onOk = { verified = true })
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Cancel", onClick = { asked = null })
            }
            return@SettingsPage
        }
        if (change == DangerChange.SET) {
            NewPinEntry(
                save = { if (graph.setDangerPin(it)) null else "Your danger PIN must be different from your normal PIN." },
                onSaved = { isSet = true; asked = null; verified = false },
            )
            return@SettingsPage
        }
        if (change == DangerChange.OFF) AlertDialog(
            onDismissRequest = { asked = null; verified = false },
            title = { Text("Turn off your danger PIN?") },
            text = { Text("If someone makes you cancel, ImSafe won't be able to send a hidden alert.") },
            confirmButton = {
                TextButton(onClick = { graph.duressPin.clear(); isSet = false; asked = null; verified = false }) { Text("Turn off", color = Safety.colors.alert) }
            },
            dismissButton = { TextButton(onClick = { asked = null; verified = false }) { Text("Keep it") } },
            containerColor = Safety.colors.card,
        )
        if (settings.dangerPinClash) {
            Notice(
                Icons.Rounded.Lock, "Your danger PIN was switched off", "It was the same as your normal PIN, so it couldn't have sent a hidden alert. Set a different one.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
            Spacer(Modifier.height(14.dp))
        }
        HelpCardInline(HelpTopics.danger)
        Spacer(Modifier.height(18.dp))
        if (isSet) {
            Notice(Icons.Rounded.Lock, "Danger PIN is on", "Enter it instead of your PIN if you're ever made to cancel.", tint = Safety.colors.ok, background = Safety.colors.okSoft)
            Spacer(Modifier.height(14.dp))
            SecondaryButton("Change danger PIN", onClick = { asked = DangerChange.SET; verified = !graph.pin.isSet })
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Turn off danger PIN", onClick = { asked = DangerChange.OFF; verified = !graph.pin.isSet })
        } else {
            PrimaryButton("Set a danger PIN", onClick = { asked = DangerChange.SET; verified = !graph.pin.isSet })
        }
    }
}

private enum class DangerChange { SET, OFF }

/** Said when a new PIN is already in use, without saying what for. */
internal const val PIN_TAKEN = "You can't use that PIN. Choose a different one."

/** Asks for the current PIN before something important is changed. */
@Composable
private fun CurrentPinEntry(why: String, onOk: () -> Unit) {
    val pin = ImSafeApp.graph.pin
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var entry by remember { mutableStateOf("") }
    var errors by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Text("Enter your current PIN", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(6.dp))
    Text(
        if (errors > 0) "That's not right. Try again." else why,
        style = MaterialTheme.typography.bodyMedium,
        color = if (errors > 0) Safety.colors.alert else Safety.colors.muted,
    )
    Spacer(Modifier.height(24.dp))
    PinDots(entry.length, errorKey = errors)
    Spacer(Modifier.height(28.dp))
    PinPad(
        onDigit = { d -> if (entry.length < 8 && !checking) entry += d },
        onBackspace = { if (!checking) entry = entry.dropLast(1) },
    )
    Spacer(Modifier.height(18.dp))
    if (entry.length >= 4) PrimaryButton("Check", busy = checking, onClick = {
        checking = true
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { pin.check(entry) }
            checking = false
            entry = ""
            if (ok) onOk() else errors++
        }
    })
}

@Composable
private fun HelpCardInline(topic: HelpTopic) {
    TopicBody(topic)
}

private enum class WordingKind(val title: String, val explain: String) {
    PHOTO("Photo", "Sent when you take a photo."),
    TAXI("Taxi", "Sent when you photograph a taxi."),
    LINK("Photo link", "The second text, with the link to the photo."),
    INVITE("Invite", "Sent when you invite a new contact."),
    SET_OFF("Setting off", "Sent when you start a walk, if you choose to tell your contacts."),
    HOME_SAFE("Arrived", "Sent when you arrive, if they were told you'd set off."),
    ALERT("Alert", "The first text when you don't check in or press for help."),
    UPDATE("Alert update", "The repeat texts during an alert, with your newest location."),
    ALL_CLEAR("All clear", "Sent when you cancel an alert with your PIN."),
    DURESS("Hidden alert", "Sent when you enter your danger PIN."),
    BATTERY("Battery low", "Sent once on a walk when your battery reaches 10%."),
}

private fun MessageWording.get(k: WordingKind) = when (k) {
    WordingKind.PHOTO -> photo
    WordingKind.TAXI -> taxi
    WordingKind.LINK -> photoLink
    WordingKind.INVITE -> invite
    WordingKind.SET_OFF -> setOff
    WordingKind.HOME_SAFE -> homeSafe
    WordingKind.ALERT -> alert
    WordingKind.UPDATE -> update
    WordingKind.ALL_CLEAR -> allClear
    WordingKind.DURESS -> duress
    WordingKind.BATTERY -> battery
}

private fun MessageWording.set(k: WordingKind, v: String) = when (k) {
    WordingKind.PHOTO -> copy(photo = v)
    WordingKind.TAXI -> copy(taxi = v)
    WordingKind.LINK -> copy(photoLink = v)
    WordingKind.INVITE -> copy(invite = v)
    WordingKind.SET_OFF -> copy(setOff = v)
    WordingKind.HOME_SAFE -> copy(homeSafe = v)
    WordingKind.ALERT -> copy(alert = v)
    WordingKind.UPDATE -> copy(update = v)
    WordingKind.ALL_CLEAR -> copy(allClear = v)
    WordingKind.DURESS -> copy(duress = v)
    WordingKind.BATTERY -> copy(battery = v)
}

private fun defaultFor(k: WordingKind) = MessageWording().get(k)

private val WordingKind.sms: SmsKind get() = when (this) {
    WordingKind.PHOTO -> SmsKind.PHOTO
    WordingKind.TAXI -> SmsKind.TAXI
    WordingKind.LINK -> SmsKind.PHOTO_LINK
    WordingKind.INVITE -> SmsKind.INVITE
    WordingKind.SET_OFF -> SmsKind.SET_OFF
    WordingKind.HOME_SAFE -> SmsKind.HOME_SAFE
    WordingKind.ALERT -> SmsKind.ALERT
    WordingKind.UPDATE -> SmsKind.UPDATE
    WordingKind.ALL_CLEAR -> SmsKind.ALL_CLEAR
    WordingKind.DURESS -> SmsKind.DURESS
    WordingKind.BATTERY -> SmsKind.BATTERY
}

@Composable
fun WordingListScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    SettingsPage("Message wording", onBack) {
        Text(
            "These are the texts your contacts get. Tap one to change it. Words in {brackets} are filled in for you.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        GroupCard {
            WordingKind.entries.forEachIndexed { i, k ->
                if (i > 0) Divider()
                val changed = settings.wording.get(k) != defaultFor(k)
                SettingRow(k.title, k.explain + if (changed) " Changed by you." else "", value = if (changed) "Edited" else "Standard", onClick = { onOpen(k.name) })
            }
        }
    }
}

@Composable
fun WordingEditScreen(kindName: String, onBack: () -> Unit) {
    val kind = WordingKind.entries.firstOrNull { it.name == kindName } ?: WordingKind.PHOTO
    val repo = ImSafeApp.graph.settings
    var field by remember { mutableStateOf(TextFieldValue(repo.value.wording.get(kind))) }
    val sms = kind.sms
    // Only what this message can really fill in, so the preview never promises something that won't be there.
    val sample = MessageValues(
        name = repo.value.userName.ifBlank { "Jon" }, contactFirstName = "Sam",
        time = System.currentTimeMillis(), latitude = 53.47123, longitude = -2.29345, accuracyMetres = 8f,
        battery = 64, plate = if (kind == WordingKind.TAXI) "AB12 CDE" else null,
        photoWillFollow = repo.value.driveConnected && (kind == WordingKind.PHOTO || kind == WordingKind.TAXI),
        link = if (kind == WordingKind.LINK) "https://drive.google.com/file/d/…/view" else null,
        due = System.currentTimeMillis() + 20 * 60_000L, destination = repo.value.places.firstOrNull()?.name ?: "Home",
        reason = Templates.reasonText(uk.jj.imsafe.data.Reason.TIME_UP),
    )
    val unknown = Templates.unknownTokens(field.text)
    val unused = Wording.unused(sms, field.text)
    val problem = Wording.problem(sms, field.text)
    val tokens = Templates.tokens.filter { it.key in Wording.fields(sms) }
    SettingsPage(kind.title, onBack) {
        Text(kind.explain, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = field, onValueChange = { field = it.copy(text = it.text.take(600)) },
            modifier = Modifier.fillMaxWidth(), minLines = 4, shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Safety.colors.card, focusedContainerColor = Safety.colors.card),
            supportingText = {
                if (problem != null) Text(problem, color = Safety.colors.alert)
                else if (unused.isNotEmpty()) Text("Left blank in this message: " + unused.joinToString { "{${it.key}}" } + ".", color = Safety.colors.warn)
                else if (unknown.isNotEmpty()) Text("Not recognised: " + unknown.joinToString { "{$it}" } + ". It will be sent as typed.", color = Safety.colors.warn)
            },
        )
        Spacer(Modifier.height(6.dp))
        Text("Tap to add", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tokens.forEach { t ->
                Text(
                    t.label,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).background(Safety.colors.cardRaised)
                        .clickable {
                            val insert = "{${t.key}}"
                            val start = field.selection.min
                            val text = field.text.substring(0, start) + insert + field.text.substring(field.selection.max)
                            field = TextFieldValue(text, TextRange(start + insert.length))
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Your contacts will see", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
        Spacer(Modifier.height(8.dp))
        Panel(color = Safety.colors.cardRaised) {
            Text(Templates.render(field.text, sample), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            tokens.joinToString("\n") { "${it.label}: ${it.explanation}" },
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Save", enabled = problem == null, onClick = {
            repo.update { it.copy(wording = it.wording.set(kind, field.text.trim())) }; onBack()
        })
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Use the standard wording", icon = Icons.Rounded.RestartAlt, onClick = { field = TextFieldValue(defaultFor(kind)) })
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var licences by remember { mutableStateOf(false) }
    SettingsPage("About", onBack) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                uk.jj.imsafe.ui.components.Mark(size = 44.dp, shieldColor = MaterialTheme.colorScheme.onSurface, pinColor = Safety.colors.alert)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("ImSafe", style = MaterialTheme.typography.titleLarge)
                    Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                    Text(uk.jj.imsafe.TorusLinks.DEVELOPER, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                    Text(uk.jj.imsafe.TorusLinks.CREDIT, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                }
            }
        }
        SectionTitle("TorusApps.com")
        GroupCard {
            // Checks only when tapped, so ImSafe still sends nothing unless you ask.
            val context = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var update by remember { mutableStateOf<String?>(null) }
            var checking by remember { mutableStateOf(false) }
            val newer = update?.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }
            SettingRow(
                if (newer != null) "Update available" else "Check for updates",
                when {
                    checking -> "Checking torusapps.com..."
                    newer != null -> "ImSafe $newer is ready. Tap to open its page and download it."
                    update != null -> "You have the latest version (${BuildConfig.VERSION_NAME})."
                    else -> "Looks at torusapps.com only when you tap here."
                },
                icon = Icons.Rounded.SystemUpdate,
                onClick = {
                    if (newer != null) openTorus(context, uk.jj.imsafe.TorusLinks.PAGE)
                    else if (!checking) {
                        checking = true
                        scope.launch {
                            val v = uk.jj.imsafe.TorusLinks.latestVersion()
                            checking = false
                            if (v == null) android.widget.Toast.makeText(context, "Couldn't reach torusapps.com. Try again later.", android.widget.Toast.LENGTH_SHORT).show()
                            update = v
                        }
                    }
                },
            )
            Divider()
            SettingRow("Website", uk.jj.imsafe.TorusLinks.PAGE.removePrefix("https://"), icon = Icons.Rounded.Language, onClick = { openTorus(context, uk.jj.imsafe.TorusLinks.PAGE) })
            Divider()
            SettingRow("More apps", "Jonathan Jackson's other apps on torusapps.com", icon = Icons.Rounded.Apps, onClick = { openTorus(context, uk.jj.imsafe.TorusLinks.HOME) })
            Divider()
            SettingRow("Privacy policy", uk.jj.imsafe.TorusLinks.PRIVACY.removePrefix("https://"), icon = Icons.Rounded.PrivacyTip, onClick = { openTorus(context, uk.jj.imsafe.TorusLinks.PRIVACY) })
            Divider()
            SettingRow("Email", uk.jj.imsafe.TorusLinks.EMAIL, icon = Icons.Rounded.Email, onClick = { openTorus(context, "mailto:" + uk.jj.imsafe.TorusLinks.EMAIL) })
            Divider()
            SettingRow("Open source (GPL-3.0)", "View source and licence", icon = Icons.Rounded.Code, onClick = { openTorus(context, uk.jj.imsafe.TorusLinks.SOURCE) })
        }
        SectionTitle("Important")
        GroupCard {
            SettingRow("What ImSafe can't do", "Not an emergency service. If you're in danger, call 999.", icon = Icons.Rounded.Shield, onClick = { onNavigate("help/limits") })
            Divider()
            SettingRow("Your privacy", "No account, nothing sent to us. Everything stays on your phone and in your own Drive.", icon = Icons.Rounded.Badge, onClick = { onNavigate("help/privacy") })
            Divider()
            SettingRow("Open-source licences", "The free software ImSafe is built with.", icon = Icons.Rounded.CameraAlt, onClick = { licences = true })
        }
    }
    if (licences) AlertDialog(
        onDismissRequest = { licences = false },
        title = { Text("Open-source licences") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "ImSafe uses these libraries, each under its own licence:\n\n" +
                        "• Android Jetpack (Compose, CameraX, WorkManager and others) - Apache License 2.0\n" +
                        "• Kotlin and kotlinx libraries - Apache License 2.0\n" +
                        "• OkHttp - Apache License 2.0\n" +
                        "• libphonenumber - Apache License 2.0\n" +
                        "• Google Play services and ML Kit - Google's terms of service\n" +
                        "• Inter typeface by Rasmus Andersson - SIL Open Font License 1.1\n\n" +
                        "Full licence texts: apache.org/licenses/LICENSE-2.0 and openfontlicense.org",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = { licences = false }) { Text("Close") } },
        containerColor = Safety.colors.card,
    )
}

/** True when [latest] is a higher version than [current] (1.0.10 > 1.0.9). */
internal fun isNewer(latest: String, current: String): Boolean {
    val a = latest.split('.').map { it.toIntOrNull() ?: 0 }
    val b = current.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

private fun openTorus(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, if (url.startsWith("mailto:")) "No email app found" else "No browser found", android.widget.Toast.LENGTH_SHORT).show()
    }
}
