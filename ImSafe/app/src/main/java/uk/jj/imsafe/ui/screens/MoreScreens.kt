// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.TileAction
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.system.PanicService
import uk.jj.imsafe.tools.FakeCall
import uk.jj.imsafe.tools.SirenActivity
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.HoldButton
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.PinPrompt
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.theme.Safety
import uk.jj.imsafe.walk.PinResult
import uk.jj.imsafe.walk.WalkEngine

// ---------- Panic triggers ----------

@Composable
fun PanicSettingsScreen(onBack: () -> Unit, onHelp: () -> Unit) {
    val context = LocalContext.current
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Panic triggers", onBack) {
        Text(
            "A way to raise the alarm without unlocking your phone or looking at it. Both are off until you switch them on.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "How it works", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHelp).padding(vertical = 6.dp),
        )
        SectionTitle("Triggers")
        GroupCard {
            SettingRow(
                "Shake hard", "Five sharp shakes. Works whenever the screen is on, and during a walk or shift even with it off.",
                icon = Icons.Rounded.Vibration,
                checked = settings.shakeTrigger,
                onCheckedChange = { v -> repo.update { it.copy(shakeTrigger = v) }; PanicService.sync(context) },
            )
            Divider()
            SettingRow(
                "Press power 5 times", "Press the side button 5 times quickly, so the screen goes on and off. Works with the phone locked. ImSafe counts the screen changing, not the button, so very fast presses can be missed.",
                icon = Icons.Rounded.PowerSettingsNew,
                checked = settings.powerTrigger,
                onCheckedChange = { v -> repo.update { it.copy(powerTrigger = v) }; PanicService.sync(context) },
            )
        }
        if (settings.powerTrigger) {
            Spacer(Modifier.height(12.dp))
            Notice(
                Icons.Rounded.WarningAmber, "Try it on your phone first",
                "Anything that turns the screen on or off 5 times in a few seconds can set this off. Some phones also use 5 presses for " +
                    "their own Emergency SOS, which can ring 999, and ImSafe may then not hear the presses. Turn on Test mode and try it. " +
                    "If it isn't reliable on your phone, use shake, or Hold for help on the Home screen.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
        }
        SectionTitle("When a trigger goes off")
        GroupCard {
            ChoiceRow(
                "Time to cancel before contacts are alerted",
                listOf(0 to "None", 5 to "5 s", 10 to "10 s", 30 to "30 s"), settings.panicCountdown,
            ) { v -> repo.update { it.copy(panicCountdown = v) } }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "The phone buzzes twice so you know it worked. With a countdown, \"Are you OK?\" shows and you can cancel with your PIN; otherwise the alert goes straight away.",
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
    }
}

// ---------- Siren and fake call ----------

@Composable
fun SirenSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Siren", onBack) {
        Text(
            "A loud alarm to draw attention and put someone off. It plays at full alarm volume, even if your phone is on silent.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        GroupCard {
            SettingRow(
                "Flash the torch", "The camera light flashes while the siren plays.",
                checked = settings.sirenTorch, onCheckedChange = { v -> repo.update { it.copy(sirenTorch = v) } },
            )
            Divider()
            SettingRow(
                "Flash the screen", "Red and white, slower than three flashes a second.",
                checked = settings.sirenScreenFlash, onCheckedChange = { v -> repo.update { it.copy(sirenScreenFlash = v) } },
            )
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Sound the siren", icon = Icons.Rounded.Campaign, onClick = {
            context.startActivity(Intent(context, SirenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        Spacer(Modifier.height(8.dp))
        Text("It's very loud. Press Stop to end it.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
    }
}

@Composable
fun FakeCallScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    var name by rememberSaveable { mutableStateOf(settings.fakeCallerName) }
    var scheduled by remember { mutableStateOf(FakeCall.scheduledAt(context)) }
    val now = rememberNow()
    if (scheduled != null && scheduled!! <= now) scheduled = null
    SettingsPage("Fake call", onBack) {
        Text(
            "Your phone rings with a call from the name you choose, so you have a reason to leave. Nobody is really called and no one is told.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { v -> name = v.take(24); repo.update { it.copy(fakeCallerName = name.trim().ifEmpty { "Mum" }) } },
            label = { Text("Who's calling") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Safety.colors.card, focusedContainerColor = Safety.colors.card),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        Spacer(Modifier.height(14.dp))
        GroupCard {
            ChoiceRow(
                "Ring in", listOf(5 to "5 s", 10 to "10 s", 30 to "30 s", 60 to "1 min", 300 to "5 min", 900 to "15 min"),
                settings.fakeCallDelaySeconds,
            ) { v -> repo.update { it.copy(fakeCallDelaySeconds = v) } }
        }
        Spacer(Modifier.height(18.dp))
        val at = scheduled
        if (at != null) {
            Notice(
                Icons.Rounded.Phone, "Ringing at ${Templates.clock(at)}",
                "In ${mmss(at - now)}. Lock your phone or put it away; it rings like a normal call.",
                tint = Safety.colors.ok, background = Safety.colors.okSoft,
            )
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Cancel the fake call", onClick = { FakeCall.cancel(context); scheduled = null })
        } else {
            PrimaryButton("Start", icon = Icons.Rounded.Phone, onClick = { scheduled = FakeCall.schedule(context) })
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Tip: the 4×2 ImSafe widget has a Fake call button, and the quick settings tile can start one too.",
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
    }
}

// ---------- Shortcuts and test mode ----------

@Composable
fun ShortcutsScreen(onBack: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Widgets and tile", onBack) {
        SectionTitle("Home-screen widgets")
        GroupCard {
            SettingRow("ImSafe photo (1×1)", "One tap opens the camera to send a photo and your location.", icon = Icons.Rounded.Widgets)
            Divider()
            SettingRow("ImSafe walk (2×1)", "Starts Walk me home. During a walk it counts down, with +10 min.", icon = Icons.Rounded.Widgets)
            Divider()
            SettingRow("ImSafe (4×2)", "Shows if ImSafe is ready, your countdown, and Photo, Taxi, Walk and Fake call buttons.", icon = Icons.Rounded.Widgets)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "To add one: touch and hold an empty part of your home screen, tap Widgets, find ImSafe and drag the one you want into place.",
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
        SectionTitle("Quick settings tile")
        GroupCard {
            Column(Modifier.padding(vertical = 6.dp)) {
                TileAction.entries.forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { repo.update { it.copy(tileAction = a) } }
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.tileAction == a, onClick = { repo.update { it.copy(tileAction = a) } },
                            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary),
                        )
                        Text(a.label, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "To add it: swipe down twice from the top of the screen, tap the pencil (or ⋮ then Edit buttons) and drag ImSafe into your tiles. The siren works from the lock screen; the others ask you to unlock first.",
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
    }
}

@Composable
fun TestModeScreen(onBack: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    val now = rememberNow()
    val on = settings.testMode(now)
    SettingsPage("Test mode", onBack) {
        Text(
            "Practise everything without worrying anyone. While test mode is on, ImSafe goes through every step and shows what would be sent, but no texts go and nobody is rung.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        if (on) {
            Notice(
                Icons.Rounded.Science, "Test mode is on until ${Templates.clock(settings.testModeUntil)}",
                "Try a short walk, let the check run out, or use a panic trigger. History shows each text as \"Test - not sent\".",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
            Spacer(Modifier.height(14.dp))
            PrimaryButton("Turn test mode off", onClick = { repo.update { it.copy(testModeUntil = 0) } })
        } else {
            PrimaryButton("Turn on for 1 hour", icon = Icons.Rounded.Science, onClick = {
                repo.update { it.copy(testModeUntil = System.currentTimeMillis() + 60 * 60_000L) }
            })
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Invites to new contacts are real and still go, because they're needed for a contact to accept. Test mode switches itself off after an hour so you can't forget it, and any practice walk or alert ends with it. A walk or alert that was already running when you turn test mode on stays real.",
            style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
        )
    }
}

// ---------- Advanced: lone working ----------

@Composable
fun AdvancedScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    SettingsPage("Advanced", onBack) {
        Text(
            "Extra features for work. Most people won't need anything here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        GroupCard {
            SettingRow(
                "Lone working", if (settings.loneWorking) "On. Start a shift from the Home screen." else "Off. Regular check-ins while you work alone.",
                icon = Icons.Rounded.Engineering, onClick = { onNavigate("settings/lone") },
            )
        }
    }
}

@Composable
fun LoneWorkingScreen(onBack: () -> Unit, onStartShift: () -> Unit, onHelp: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val repo = ImSafeApp.graph.settings
    SettingsPage("Lone working", onBack) {
        Text(
            "For anyone who works alone: on a site, visiting homes, on a late shift. ImSafe asks \"Are you OK?\" at regular times. Miss one and your contacts are alerted with your location.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "How it works", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHelp).padding(vertical = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        GroupCard {
            SettingRow(
                "Lone working", "Shows a Lone working button on the Home screen.",
                icon = Icons.Rounded.Engineering,
                checked = settings.loneWorking, onCheckedChange = { v -> repo.update { it.copy(loneWorking = v) } },
            )
        }
        if (settings.loneWorking) {
            SectionTitle("Check-ins")
            GroupCard {
                ChoiceRow(
                    "Ask if I'm OK every",
                    listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 90 to "90 min", 120 to "2 hours"),
                    settings.loneIntervalMinutes,
                ) { v -> repo.update { it.copy(loneIntervalMinutes = v) } }
                Divider()
                SettingRow(
                    "Fall detection", "If the phone senses a fall and then lies still, you're asked if you're OK straight away. Uses more battery.",
                    checked = settings.fallDetection, onCheckedChange = { v -> repo.update { it.copy(fallDetection = v) } },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Dropping your phone can look like a fall. If it does, just enter your PIN. Your PIN, danger PIN, alarm and alert settings are the same as for walks.",
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
            )
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Start a shift", icon = Icons.Rounded.Engineering, onClick = onStartShift)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = ImSafeApp.graph
    val state by graph.journeys.flow.collectAsStateWithLifecycle()
    val settings by graph.settings.flow.collectAsStateWithLifecycle()
    val contacts by graph.contacts.flow.collectAsStateWithLifecycle()
    val j = state.current.visible()?.takeIf { it.kind == JourneyKind.LONE_WORK }
    val now = rememberNow()
    var ending by rememberSaveable { mutableStateOf(false) }
    var endedLooksNormal by rememberSaveable { mutableStateOf(false) }
    val fall by uk.jj.imsafe.walk.JourneyService.fallWatch.collectAsStateWithLifecycle()
    // A walk or an alert has to be ended with the PIN before a shift can start.
    val other = state.current.visible()?.takeIf { it.kind != JourneyKind.LONE_WORK }

    androidx.compose.runtime.LaunchedEffect(j?.phase) {
        if (j?.phase == Phase.CHECKING || j?.phase == Phase.ALERTING) {
            context.startActivity(Intent(context, uk.jj.imsafe.walk.EmergencyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    Scaffold(topBar = { TopBar("Lone working", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (j == null) {
                Spacer(Modifier.height(20.dp))
                Icon(Icons.Rounded.Engineering, null, modifier = Modifier.size(56.dp), tint = Safety.colors.muted)
                Spacer(Modifier.height(12.dp))
                Text(if (endedLooksNormal) "Shift ended" else "Start a lone-working shift", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    "ImSafe will ask \"Are you OK?\" every ${intervalText(settings.loneIntervalMinutes)} until you end the shift.",
                    style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                GroupCard {
                    ChoiceRow(
                        "Check-in every",
                        listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 90 to "90 min", 120 to "2 hours"),
                        settings.loneIntervalMinutes,
                    ) { v -> graph.settings.update { it.copy(loneIntervalMinutes = v) } }
                }
                Spacer(Modifier.height(16.dp))
                val ready = contacts.contacts.reachable().isNotEmpty()
                if (!ready) {
                    Notice(
                        Icons.Rounded.WarningAmber, "No one to alert", "Add a contact before you start a shift.",
                        tint = Safety.colors.alert, background = Safety.colors.alertSoft,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (other != null) {
                    Notice(
                        Icons.Rounded.WarningAmber, if (other.kind == JourneyKind.WALK) "A walk is already running" else "An alert is already running",
                        "End it with your PIN before you start a shift.",
                        tint = Safety.colors.warn, background = Safety.colors.warnSoft,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                PrimaryButton("Start shift", enabled = ready && other == null, onClick = {
                    endedLooksNormal = false
                    WalkEngine.startShift(context, graph.settings.value.loneIntervalMinutes, null)
                })
                return@Column
            }
            val left = j.dueAt - now
            val total = (j.intervalMinutes.coerceAtLeast(5) * 60_000L)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                val ring = when {
                    left < 60_000 -> Safety.colors.alert
                    left < 5 * 60_000 -> Safety.colors.warn
                    else -> Safety.colors.ok
                }
                val track = Safety.colors.card
                Canvas(Modifier.fillMaxSize()) {
                    val inset = 14.dp.toPx()
                    val arc = Size(size.width - inset * 2, size.height - inset * 2)
                    drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arc, style = Stroke(14.dp.toPx()))
                    drawArc(
                        ring, -90f, 360f * (left.coerceAtLeast(0).toFloat() / total).coerceAtMost(1f), false,
                        topLeft = Offset(inset, inset), size = arc, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(mmss(left), style = MaterialTheme.typography.displayMedium)
                    Text("check in by ${Templates.clock(j.dueAt)}", style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("On shift since ${Templates.clock(j.startedAt)}", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Every ${intervalText(j.intervalMinutes)} · ${j.checkIns} check-in${if (j.checkIns == 1) "" else "s"} so far" +
                    (if (!settings.fallDetection) "" else when (fall) {
                        uk.jj.imsafe.walk.FallWatch.WATCHING -> " · fall detection on"
                        uk.jj.imsafe.walk.FallWatch.PAUSED -> " · fall detection paused"
                        uk.jj.imsafe.walk.FallWatch.OFF -> " · fall detection starting"
                        uk.jj.imsafe.walk.FallWatch.UNAVAILABLE -> ""
                    }),
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, textAlign = TextAlign.Center,
            )
            if (settings.fallDetection && fall == uk.jj.imsafe.walk.FallWatch.UNAVAILABLE) {
                Spacer(Modifier.height(10.dp))
                Notice(
                    Icons.Rounded.WarningAmber, "Fall detection isn't working", "This phone's motion sensor isn't available, so a fall won't be noticed. Your check-ins still work.",
                    tint = Safety.colors.warn, background = Safety.colors.warnSoft,
                )
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton(
                "Check in now", icon = Icons.Rounded.CheckCircle, onClick = { WalkEngine.checkIn(context) },
                color = Safety.colors.ok, contentColor = Safety.colors.onOk,
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("End shift", onClick = { ending = true })
            Spacer(Modifier.height(18.dp))
            HoldButton(
                "Hold to send an alert now", "Keep holding…", Safety.colors.alert,
                onDone = { WalkEngine.startAlert(context, Reason.MANUAL) },
            )
            Spacer(Modifier.height(28.dp))
        }
    }

    if (ending && j != null) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { ending = false }, sheetState = sheet, containerColor = Safety.colors.card) {
            PinPrompt(
                "End your shift", "Enter your PIN to show you're safe.",
                onResult = { r ->
                    when (r) {
                        PinResult.OK -> WalkEngine.endSafely(context, EndReason.ENDED_BY_USER)
                        PinResult.DURESS -> WalkEngine.duress(context)
                        PinResult.WRONG -> Unit
                    }
                    if (r != PinResult.WRONG) {
                        ending = false; endedLooksNormal = true
                    }
                },
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            )
        }
    }
}

fun intervalText(minutes: Int) = when {
    minutes % 60 == 0 && minutes >= 60 -> if (minutes == 60) "hour" else "${minutes / 60} hours"
    else -> "$minutes minutes"
}

/** The row of smaller tools on Home: siren and fake call. */
@Composable
fun ToolsRow(onSiren: () -> Unit, onFakeCall: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolTile(Modifier.weight(1f), Icons.Rounded.Campaign, "Siren", "Loud alarm", onSiren)
        ToolTile(Modifier.weight(1f), Icons.Rounded.Phone, "Fake call", "A reason to leave", onFakeCall)
    }
}

@Composable
private fun ToolTile(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.clip(shape).background(Safety.colors.card)
            .then(Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(Safety.colors.cardRaised), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
        }
    }
}
