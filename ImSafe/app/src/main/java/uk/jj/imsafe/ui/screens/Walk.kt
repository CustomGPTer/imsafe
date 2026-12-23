// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Geo
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.system.Special
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.HoldButton
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.Panel
import uk.jj.imsafe.ui.components.PinPrompt
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.components.rememberResumeTick
import uk.jj.imsafe.ui.theme.Safety
import uk.jj.imsafe.walk.EmergencyActivity
import uk.jj.imsafe.walk.PinResult
import uk.jj.imsafe.walk.WalkEngine
import kotlin.math.roundToInt

private val placeJson = Json { ignoreUnknownKeys = true }
fun Place.encode(): String = placeJson.encodeToString(Place.serializer(), this)
fun decodePlace(s: String?): Place? = try {
    s?.let { placeJson.decodeFromString(Place.serializer(), it) }
} catch (_: Exception) {
    null
}

fun distanceText(m: Double): String = when {
    m < 950 -> "${(m / 10).roundToInt() * 10} m"
    else -> String.format(java.util.Locale.UK, "%.1f km", m / 1000)
}

/** A walk that the user should see as running (a danger-PIN alert is kept hidden). */
fun Journey?.visible(): Journey? = this?.takeIf { it.phase == Phase.WALKING || it.phase == Phase.CHECKING || it.phase == Phase.ALERTING }

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(
        Modifier.clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Safety.colors.card)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else Safety.colors.hairline, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(16.dp), tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
    }
}

/** Choose where you're going (or just a time) and start. */
@Composable
fun WalkSetupScreen(
    picked: Place?,
    onPickedUsed: () -> Unit,
    onBack: () -> Unit,
    onPickOnMap: () -> Unit,
    onStarted: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val context = LocalContext.current
    val graph = ImSafeApp.graph
    val settings by graph.settings.flow.collectAsStateWithLifecycle()
    val contacts by graph.contacts.flow.collectAsStateWithLifecycle()
    val tick = rememberResumeTick()
    var destJson by rememberSaveable { mutableStateOf<String?>(null) }
    var timerOnly by rememberSaveable { mutableStateOf(false) }
    var timerMinutes by rememberSaveable { mutableIntStateOf(20) }
    var extra by rememberSaveable { mutableIntStateOf(settings.extraMinutes) }
    var tell by rememberSaveable { mutableStateOf(false) }
    var fix by remember { mutableStateOf<Fix?>(null) }
    var locating by remember { mutableStateOf(true) }
    var manualMinutes by rememberSaveable { mutableIntStateOf(20) }

    LaunchedEffect(picked) {
        if (picked != null) {
            destJson = picked.encode(); timerOnly = false; onPickedUsed()
        }
    }
    LaunchedEffect(Unit) {
        fix = Locator.current(context, 10_000) ?: Locator.lastKnown(context)
        locating = false
    }
    val dest = decodePlace(destJson)
    val straight = if (dest != null && fix != null) Geo.distance(fix!!.latitude, fix!!.longitude, dest.latitude, dest.longitude) else null
    val walkMinutes = straight?.let { Geo.walkingMinutes(it, settings.walkSpeed.metresPerSecond) }
    val total = when {
        timerOnly -> timerMinutes
        dest == null -> null
        walkMinutes != null -> walkMinutes + extra
        else -> manualMinutes
    }
    val recipients = contacts.contacts.reachable()
    val smsOk = remember(tick) { Need.SEND_SMS.granted(context) }
    val callsOk = remember(tick) { Need.CALLS.granted(context) }
    val batteryOk = remember(tick) { Special.BATTERY.ok(context) }
    val soundOk = remember(tick, settings) {
        settings.checkAlarm != uk.jj.imsafe.data.CheckAlarm.SOUND_AND_VIBRATE || uk.jj.imsafe.system.AlarmVolume.percent(context) > 0
    }
    val precise = remember(tick) { Locator.access(context) != uk.jj.imsafe.location.LocationAccess.APPROXIMATE }
    val pinSet = graph.pin.isSet
    val alreadyThere = !timerOnly && straight != null && straight < 80.0

    Scaffold(topBar = { TopBar("Walk me home", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(
                    "If you don't arrive or check in by the time below, ImSafe asks if you're OK. No answer, and your contacts are texted and rung.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                SectionTitle("Where to?")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    settings.places.forEach { p ->
                        Chip(p.name, !timerOnly && dest == p, onClick = { destJson = p.encode(); timerOnly = false }, icon = Icons.Rounded.Home)
                    }
                    Chip("Pick on map", false, onClick = onPickOnMap, icon = Icons.Rounded.Map)
                    Chip("Just a timer", timerOnly, onClick = { timerOnly = true }, icon = Icons.Rounded.Timer)
                }
                Spacer(Modifier.height(14.dp))
                when {
                    timerOnly -> Panel {
                        Text("How long?", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 15, 20, 30, 45, 60, 90).forEach { m -> Chip("$m min", timerMinutes == m, onClick = { timerMinutes = m }) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("With no place picked, end the walk yourself when you're safe.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                    }
                    dest != null -> Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LocationOn, null, tint = Safety.colors.alert)
                            Spacer(Modifier.width(8.dp))
                            Text(dest.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        when {
                            locating -> Text("Finding where you are…", style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
                            walkMinutes != null -> Text(
                                "${distanceText(straight!!)} away in a straight line - about $walkMinutes min walking.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            else -> {
                                Text("Couldn't find where you are, so choose a time:", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(8.dp))
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(10, 15, 20, 30, 45, 60).forEach { m -> Chip("$m min", manualMinutes == m, onClick = { manualMinutes = m }) }
                                }
                            }
                        }
                        if (walkMinutes != null) {
                            Spacer(Modifier.height(12.dp))
                            Text("Extra time for stops", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0, 5, 10, 15, 20, 30).forEach { m -> Chip("+$m", extra == m, onClick = { extra = m }) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("The walk ends by itself when you get within about 50 m.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                    }
                    else -> Panel {
                        Text("Pick a place or choose Just a timer.", style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
                    }
                }
                if (alreadyThere) {
                    Spacer(Modifier.height(10.dp))
                    Notice(
                        Icons.Rounded.WarningAmber, "You're already there", "That place is less than 80 m away. Pick somewhere else, or choose Just a timer.",
                        tint = Safety.colors.warn, background = Safety.colors.warnSoft,
                    )
                }
                if (total != null && !alreadyThere) {
                    Spacer(Modifier.height(14.dp))
                    val due = System.currentTimeMillis() + total * 60_000L
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Safety.colors.okSoft).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Check in by", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
                            Text(Templates.clock(due), style = MaterialTheme.typography.headlineMedium)
                        }
                        Text("$total min", style = MaterialTheme.typography.titleMedium)
                    }
                }
                SectionTitle("Contacts")
                GroupCard {
                    SettingRow(
                        "Text them that I've set off",
                        "They'll know where you're heading and when you're due, and get a text when you arrive.",
                        checked = tell, onCheckedChange = { tell = it },
                    )
                }
                if (recipients.isEmpty() || !pinSet || !smsOk || !callsOk || !batteryOk || !soundOk || !precise) {
                    SectionTitle("Before you go")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (recipients.isEmpty()) Notice(
                            Icons.Rounded.WarningAmber, "No one to alert", "Add a contact first.",
                            tint = Safety.colors.alert, background = Safety.colors.alertSoft, action = "Add a contact", onAction = { onNavigate("contacts") },
                        )
                        if (!pinSet) Notice(
                            Icons.Rounded.WarningAmber, "Set a PIN first", "You need a PIN to end a walk or cancel an alert.",
                            tint = Safety.colors.alert, background = Safety.colors.alertSoft, action = "Set a PIN", onAction = { onNavigate("settings/pin") },
                        )
                        if (!smsOk) Notice(
                            Icons.Rounded.WarningAmber, "Texts aren't allowed", "Alerts can't be sent until you allow texts.",
                            tint = Safety.colors.alert, background = Safety.colors.alertSoft, action = "Fix this", onAction = { onNavigate("permissions") },
                        )
                        if (!callsOk) Notice(
                            Icons.Rounded.WarningAmber, "Calls aren't allowed", "Contacts will be texted but not rung.",
                            tint = Safety.colors.warn, background = Safety.colors.warnSoft, action = "Fix this", onAction = { onNavigate("permissions") },
                        )
                        if (!soundOk) Notice(
                            Icons.Rounded.WarningAmber, "Your alarm volume is off", "\"Are you OK?\" will only vibrate. Turn the alarm volume up to hear it.",
                            tint = Safety.colors.warn, background = Safety.colors.warnSoft, action = "Volume", onAction = { uk.jj.imsafe.system.AlarmVolume.open(context) },
                        )
                        if (!precise) Notice(
                            Icons.Rounded.WarningAmber, "Only approximate location is allowed", "The walk can't end by itself when you arrive, so end it with your PIN.",
                            tint = Safety.colors.warn, background = Safety.colors.warnSoft, action = "Fix this", onAction = { onNavigate("permissions") },
                        )
                        if (!batteryOk) Notice(
                            Icons.Rounded.WarningAmber, "Battery saver may stop the timer", "Let ImSafe run in the background so the walk keeps going.",
                            tint = Safety.colors.warn, background = Safety.colors.warnSoft, action = "Allow", onAction = { Special.BATTERY.open(context) },
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp).navigationBarsPadding()) {
                val running by graph.journeys.flow.collectAsStateWithLifecycle()
                val busy = running.current.visible()
                if (busy != null) {
                    Notice(
                        Icons.Rounded.WarningAmber,
                        if (busy.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK) "A shift is already running" else "A walk is already running",
                        "End it with your PIN before you start another.",
                        tint = Safety.colors.warn, background = Safety.colors.warnSoft, action = "Open it",
                        onAction = { onNavigate(if (busy.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK) "shift" else "walk") },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                PrimaryButton(
                    "Start walk", icon = Icons.AutoMirrored.Rounded.DirectionsWalk,
                    enabled = total != null && recipients.isNotEmpty() && pinSet && !alreadyThere && busy == null,
                    onClick = {
                        WalkEngine.start(context, if (timerOnly) null else dest, total ?: return@PrimaryButton, tell, fix)
                        onStarted()
                    },
                )
            }
        }
    }
}

@Composable
internal fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis(); delay(1_000)
        }
    }
    return now
}

internal fun mmss(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(java.util.Locale.UK, "%d:%02d:%02d", h, m, sec)
    else String.format(java.util.Locale.UK, "%d:%02d", m, sec)
}

/** The walk in progress. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalkScreen(onBack: () -> Unit, onNewWalk: () -> Unit) {
    val context = LocalContext.current
    val state by ImSafeApp.graph.journeys.flow.collectAsStateWithLifecycle()
    val j = state.current.visible()
    val now = rememberNow()
    var ending by rememberSaveable { mutableStateOf(false) }
    var endedLooksNormal by rememberSaveable { mutableStateOf(false) }

    // A check or alert always gets its own full screen.
    LaunchedEffect(j?.phase) {
        if (j?.phase == Phase.CHECKING || j?.phase == Phase.ALERTING) {
            context.startActivity(Intent(context, EmergencyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    if (j != null && j.holdMode && j.phase == Phase.WALKING) {
        HoldMode(j)
        return
    }

    Scaffold(topBar = { TopBar("Walk me home", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        if (j == null) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, null, modifier = Modifier.size(56.dp), tint = Safety.colors.muted)
                Spacer(Modifier.height(12.dp))
                Text(if (endedLooksNormal) "Walk ended" else "No walk running", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Start a walk", onClick = onNewWalk)
            }
            return@Scaffold
        }
        val left = j.dueAt - now
        val total = (j.dueAt - j.startedAt).coerceAtLeast(1)
        val fix = j.lastFix
        val distLeft = if (j.destination != null && fix != null)
            Geo.distance(fix.latitude, fix.longitude, j.destination.latitude, j.destination.longitude) else null
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
                val ring = when {
                    left < 60_000 -> Safety.colors.alert
                    left < 5 * 60_000 -> Safety.colors.warn
                    else -> Safety.colors.ok
                }
                val track = Safety.colors.card
                Canvas(Modifier.fillMaxSize()) {
                    val inset = 14.dp.toPx()
                    val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                    drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(14.dp.toPx()))
                    drawArc(
                        ring, -90f, 360f * (left.coerceAtLeast(0).toFloat() / total), false,
                        topLeft = Offset(inset, inset), size = arcSize, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(mmss(left), style = MaterialTheme.typography.displayMedium)
                    Text("due by ${Templates.clock(j.dueAt)}", style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(j.destination?.let { "Walking to ${it.name}" } ?: "Timer walk", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    distLeft != null -> "${distanceText(distLeft)} to go"
                    fix == null -> "Waiting for your location…"
                    else -> "End the walk yourself when you're safe"
                } + (fix?.let { " · location ${((now - it.time) / 1000).coerceAtLeast(0)} s ago" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, textAlign = TextAlign.Center,
            )
            val lost = fix != null && now - fix.time > 2 * 60_000L
            if (lost) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Location lost for ${(now - fix!!.time) / 60_000L} min. The timer still runs, but the walk can't end by itself until it's back.",
                    style = MaterialTheme.typography.bodySmall, color = Safety.colors.warn, textAlign = TextAlign.Center,
                )
            }
            if (j.toldContacts) {
                Spacer(Modifier.height(4.dp))
                Text("Your contacts know you've set off.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(5, 10, 15).forEach { m ->
                    SecondaryButton("+$m min", onClick = { WalkEngine.extend(context, m) }, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                "I'm there - end walk", onClick = { ending = true },
                color = Safety.colors.ok, contentColor = Safety.colors.onOk,
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Hold mode", icon = Icons.Rounded.PanTool, onClick = { WalkEngine.setHoldMode(context, true) })
            Spacer(Modifier.height(6.dp))
            Text(
                "For dark stretches: keep your thumb on the screen. Let go and don't enter your PIN within 10 seconds, and your contacts are alerted.",
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, textAlign = TextAlign.Center,
            )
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
                "End your walk", "Enter your PIN to show you're safe.",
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

/** Keep a thumb on the screen; letting go starts a 10 second countdown. */
@Composable
private fun HoldMode(j: Journey) {
    val context = LocalContext.current
    val view = LocalView.current
    var holding by remember { mutableStateOf(false) }
    var exitPin by remember { mutableStateOf(false) }
    val now = rememberNow()

    androidx.compose.runtime.DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { if (!holding) exitPin = true }

    // The countdown belongs to the walk, not to this screen: the service raises the alert when it
    // ends, whether or not this screen is still here.
    val released = j.holdEndsAt
    val left = if (released != null) kotlin.math.ceil((released - now) / 1000.0).toInt().coerceIn(0, WalkEngine.HOLD_SECONDS) else WalkEngine.HOLD_SECONDS

    Box(
        Modifier.fillMaxSize().background(if (released != null) Color(0xFF2A0A0C) else MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        if (released != null || exitPin) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (released != null) {
                    Text("$left", style = MaterialTheme.typography.displayLarge, color = Color.White)
                    Text("You let go. Enter your PIN, or your contacts are alerted.", color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                }
                PinPrompt(
                    if (released != null) "Enter your PIN" else "Leave hold mode",
                    if (released != null) "To show you're OK" else "Enter your PIN to stop holding",
                    textColor = if (released != null) Color.White else MaterialTheme.colorScheme.onSurface,
                    onResult = { r ->
                        if (r != PinResult.WRONG) {
                            // Same steps for both PINs. The danger PIN also sends the hidden alert.
                            if (r == PinResult.DURESS) WalkEngine.duress(context, ending = false)
                            WalkEngine.holdAnswered(context, leave = exitPin)
                            exitPin = false
                        }
                    },
                )
                if (exitPin && released == null) {
                    TextButton(onClick = { exitPin = false }) { Text("Back to holding") }
                }
            }
            return@Box
        }
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Hold mode", style = MaterialTheme.typography.headlineMedium)
            Text(
                if (holding) "Keep holding. Let go and you have 10 seconds to enter your PIN."
                else "Put your thumb on the circle and keep it there.",
                style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(240.dp).clip(CircleShape)
                    .background(if (holding) Safety.colors.okSoft else Safety.colors.card)
                    .border(4.dp, if (holding) Safety.colors.ok else Safety.colors.hairline, CircleShape)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            holding = true
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                // Also runs if the screen is taken away with a thumb still on it.
                                holding = false
                                WalkEngine.holdReleased(context)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PanTool, null, modifier = Modifier.size(64.dp), tint = if (holding) Safety.colors.ok else Safety.colors.muted)
            }
            Spacer(Modifier.weight(1f))
            if (!holding) TextButton(onClick = { exitPin = true }) { Text("Leave hold mode") }
        }
    }
}

/** Settings > Saved places. */
@Composable
fun PlacesScreen(onBack: () -> Unit, onAdd: () -> Unit) {
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Place?>(null) }
    Scaffold(topBar = { TopBar("Saved places", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                "Places you walk to often, like Home. They appear at the top of Walk me home.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            if (settings.places.isNotEmpty()) {
                GroupCard {
                    settings.places.forEachIndexed { i, p ->
                        if (i > 0) Divider()
                        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Home, null, tint = Safety.colors.muted)
                            Spacer(Modifier.width(14.dp))
                            Text(p.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { deleting = p }) { Icon(Icons.Rounded.DeleteOutline, "Remove ${p.name}") }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (settings.places.size < 12) PrimaryButton("Add a place", icon = Icons.Rounded.Add, onClick = onAdd)
            Spacer(Modifier.height(24.dp))
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove ${p.name}?") },
            confirmButton = {
                TextButton(onClick = {
                    ImSafeApp.graph.settings.update { s -> s.copy(places = s.places.filterNot { it == p }) }
                    deleting = null
                }) { Text("Remove", color = Safety.colors.alert) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
            containerColor = Safety.colors.card,
        )
    }
}
