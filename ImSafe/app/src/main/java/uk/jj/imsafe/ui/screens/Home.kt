// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.capture.CaptureActivity
import uk.jj.imsafe.data.Contact
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.ShareStatus
import uk.jj.imsafe.data.Tone
import uk.jj.imsafe.data.Outbox
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.Share
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.location.LocationAccess
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.sms.SmsOutlook
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.ui.components.Avatar
import uk.jj.imsafe.ui.components.Mark
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.SectionTitle
import uk.jj.imsafe.ui.components.rememberResumeTick
import uk.jj.imsafe.ui.theme.Safety
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Severity { BLOCKER, WARNING }

data class Problem(
    val key: String,
    val severity: Severity,
    val icon: ImageVector,
    val title: String,
    val text: String,
    val action: String,
    val route: String,
)

/** Everything that would stop a message getting through, worst first. */
fun findProblems(context: Context, settings: Settings, contacts: List<Contact>, outbox: Outbox): List<Problem> {
    val out = mutableListOf<Problem>()
    val reachable = contacts.reachable()
    if (reachable.isEmpty()) out += Problem(
        "contacts", Severity.BLOCKER, Icons.Rounded.Group, "No one to tell",
        "Add at least one contact so ImSafe has someone to let know.", "Add a contact", "contacts",
    )
    if (!Need.SEND_SMS.granted(context)) out += Problem(
        "sms", Severity.BLOCKER, Icons.Rounded.Sms, "Texts can't be sent",
        "ImSafe isn't allowed to send texts yet, so your contacts won't hear from you.", "Fix this", "permissions",
    )
    val damaged = ImSafeApp.graph.damaged.value
    if (damaged.isNotEmpty()) out.add(0, Problem(
        "damaged", Severity.BLOCKER, Icons.Rounded.ErrorOutline, "Some of ImSafe's data was damaged",
        "Check ${damaged.map { damageText(it) }.distinct().joinToString(", ")}. Anything that could be read was kept, and a copy of the damaged file is still on the phone.",
        "I've checked", DAMAGE_SEEN,
    ))
    if (Locator.access(context) == LocationAccess.APPROXIMATE) out += Problem(
        "approx", Severity.WARNING, Icons.Rounded.LocationOff, "Location is approximate",
        "Your messages can only say roughly where you are, and walks can't end by themselves.", "Fix this", "permissions",
    )
    if (!Locator.hasPermission(context)) out += Problem(
        "loc", Severity.BLOCKER, Icons.Rounded.LocationOff, "Location isn't allowed",
        "Your messages can't say where you are.", "Fix this", "permissions",
    ) else if (!Locator.locationSwitchedOn(context)) out += Problem(
        "locoff", Severity.WARNING, Icons.Rounded.LocationOff, "Location is switched off",
        "Turn on Location in your phone's quick settings so messages can say where you are.", "Show me", "permissions",
    )
    if (!Need.NOTIFICATIONS.granted(context)) out += Problem(
        "notif", Severity.WARNING, Icons.Rounded.WarningAmber, "Notifications are off",
        "Walk me home needs them to show \"Are you OK?\" when your phone is locked.", "Fix this", "permissions",
    )
    val now = System.currentTimeMillis()
    val recent = outbox.messages.filter { now - it.createdAt < SmsSender.GIVE_UP_AFTER_MS }
    val retrying = recent.count { it.state == SmsState.FAILED && SmsSender.outlook(it, now) == SmsOutlook.RETRYING }
    val blocked = recent.count { SmsSender.outlook(it, now) == SmsOutlook.NEEDS_PERMISSION }
    val gaveUp = recent.count { it.state == SmsState.FAILED && SmsSender.outlook(it, now) == SmsOutlook.GAVE_UP }
    if (gaveUp > 0) out += Problem(
        "gaveup", Severity.WARNING, Icons.Rounded.ErrorOutline,
        if (gaveUp == 1) "1 text didn't go" else "$gaveUp texts didn't go",
        "ImSafe has stopped trying. Let them know another way, or try again from History.", "See history", "history",
    )
    if (retrying > 0) out += Problem(
        "stuck", Severity.WARNING, Icons.Rounded.Schedule,
        if (retrying == 1) "1 text hasn't gone yet" else "$retrying texts haven't gone yet",
        if (recent.any { it.state == SmsState.FAILED && it.lastError?.contains("signal", ignoreCase = true) == true })
            "ImSafe keeps trying by itself. They'll go as soon as there's signal." else "ImSafe keeps trying by itself.",
        "See history", "history",
    )
    if (blocked > 0) out += Problem(
        "blocked", Severity.WARNING, Icons.Rounded.Schedule,
        if (blocked == 1) "1 text is waiting for permission" else "$blocked texts are waiting for permission",
        "They go as soon as you allow ImSafe to send texts.", "Fix this", "permissions",
    )
    if (settings.driveConnected && settings.driveNeedsSignIn) out += Problem(
        "drive", Severity.WARNING, Icons.Rounded.CloudOff, "Photo links paused",
        "Sign in to Google Drive again so your contacts get your photos. Texts are still going out.", "Sign in", "drive",
    )
    val waiting = contacts.filter { it.status == ContactStatus.WAITING || it.status == ContactStatus.NOT_INVITED }
    if (waiting.isNotEmpty() && reachable.isNotEmpty()) out += Problem(
        "waiting", Severity.WARNING, Icons.Rounded.WarningAmber,
        if (waiting.size == 1) "${waiting[0].firstName} hasn't confirmed yet" else "${waiting.size} contacts haven't confirmed yet",
        "They still get your messages. Ask them to reply YES to the invite, or tick them yourself.", "Contacts", "contacts",
    )
    return out
}

/** Not a screen: tapping it means the user has read the warning about damaged data. */
private const val DAMAGE_SEEN = "damage-seen"

private fun damageText(store: String) = when (store) {
    "contacts" -> "your contacts"
    "settings" -> "your settings"
    "pin" -> "your PIN"
    "duress" -> "your danger PIN"
    "journey" -> "whether a walk was running"
    else -> "your history"
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun HomeScreen(onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val graph = ImSafeApp.graph
    val settings by graph.settings.flow.collectAsStateWithLifecycle()
    val contacts by graph.contacts.flow.collectAsStateWithLifecycle()
    val outbox by graph.outbox.flow.collectAsStateWithLifecycle()
    val shares by graph.shares.flow.collectAsStateWithLifecycle()
    val tick = rememberResumeTick()
    val damaged by graph.damaged.collectAsStateWithLifecycle()
    val problems = remember(tick, settings, contacts, outbox, damaged) { findProblems(context, settings, contacts.contacts, outbox) }
    var firstUse by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(kind: ShareKind) {
        val key = if (kind == ShareKind.TAXI) "taxi" else "photo"
        if (key !in graph.settings.value.helpSeen) firstUse = key
        else context.startActivity(CaptureActivity.intent(context, kind))
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(size = 30.dp, shieldColor = MaterialTheme.colorScheme.onBackground, pinColor = Safety.colors.alert, fillAlpha = 0f)
            Spacer(Modifier.width(10.dp))
            Text("ImSafe", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { onNavigate("help") }) { Icon(Icons.AutoMirrored.Rounded.HelpOutline, "Help") }
            IconButton(onClick = { onNavigate("settings") }) { Icon(Icons.Rounded.Settings, "Settings") }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "${greeting()}${settings.userName.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(14.dp))
        if (settings.testMode()) {
            TestModeBanner(settings.testModeUntil, onClick = { onNavigate("settings/test") })
            Spacer(Modifier.height(12.dp))
        }
        val journeys by graph.journeys.flow.collectAsStateWithLifecycle()
        val walk = journeys.current.visible()
        if (walk != null) ActiveWalkCard(walk, onOpen = {
            when {
                walk.phase != uk.jj.imsafe.data.Phase.WALKING -> context.startActivity(
                    android.content.Intent(context, uk.jj.imsafe.walk.EmergencyActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                walk.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK -> onNavigate("shift")
                else -> onNavigate("walk")
            }
        })
        else StatusCard(problems, contacts.contacts.reachable().size) { if (it == DAMAGE_SEEN) graph.damageSeen() else onNavigate(it) }
        Spacer(Modifier.height(14.dp))
        if (walk == null) {
            WalkTile(onClick = {
                if ("walk" !in graph.settings.value.helpSeen) firstUse = "walk" else onNavigate("walk/new")
            })
            Spacer(Modifier.height(12.dp))
            if (settings.loneWorking) {
                LoneTile(onClick = {
                    if ("lone" !in graph.settings.value.helpSeen) firstUse = "lone" else onNavigate("shift")
                })
                Spacer(Modifier.height(12.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(
                Modifier.weight(1f), Icons.Rounded.CameraAlt, "Photo", "Picture + where you are",
                Safety.colors.alert, onClick = { open(ShareKind.PHOTO) },
            )
            ActionTile(
                Modifier.weight(1f), Icons.Rounded.LocalTaxi, "Taxi", "Snap the plate first",
                Safety.colors.warn, onClick = { open(ShareKind.TAXI) },
            )
        }
        Spacer(Modifier.height(12.dp))
        uk.jj.imsafe.ui.components.HoldButton(
            "Hold for help", "Keep holding to alert your contacts…", Safety.colors.alert,
            onDone = {
                uk.jj.imsafe.walk.WalkEngine.startAlert(context, uk.jj.imsafe.data.Reason.MANUAL)
                context.startActivity(
                    android.content.Intent(context, uk.jj.imsafe.walk.EmergencyActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        ToolsRow(
            onSiren = {
                context.startActivity(
                    android.content.Intent(context, uk.jj.imsafe.tools.SirenActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
            onFakeCall = { onNavigate("fakecall") },
        )
        SectionTitle("Your contacts")
        ContactsStrip(contacts.contacts, onNavigate)
        val recent = shares.shares.sortedByDescending { it.createdAt }.take(5)
        if (recent.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Recent", Modifier.weight(1f))
                Text(
                    "See all", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp).clip(CircleShape).clickable { onNavigate("history") }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Safety.colors.card)
                    .border(1.dp, Safety.colors.hairline, RoundedCornerShape(22.dp)),
            ) {
                recent.forEachIndexed { i, s ->
                    if (i > 0) uk.jj.imsafe.ui.components.Divider()
                    ShareRow(s, outbox, onClick = { onNavigate("share/${s.id}") })
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Spacer(Modifier.navigationBarsPadding())
    }

    firstUse?.let { key ->
        val topic = HelpTopics.byKey(key) ?: HelpTopics.photo
        FirstUseSheet(topic, onDismiss = {
            graph.settings.markHelpSeen(key)
            firstUse = null
            if (key == "walk") onNavigate("walk/new")
            else if (key == "lone") onNavigate("shift")
            else context.startActivity(CaptureActivity.intent(context, if (key == "taxi") ShareKind.TAXI else ShareKind.PHOTO))
        })
    }
}

@Composable
private fun WalkTile(onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF2F80ED), Color(0xFF1C5FBF))))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(17.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Walk me home", style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text("A timer that alerts your contacts if you don't arrive", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Color.White)
    }
}

@Composable
private fun LoneTile(onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF0F9F8F), Color(0xFF0A6E64))))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Engineering, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Lone working", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("Check-ins while you work alone", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Color.White)
    }
}

@Composable
private fun TestModeBanner(until: Long, onClick: () -> Unit) {
    Notice(
        Icons.Rounded.Science, "Test mode until ${Templates.clock(until)}",
        "Nothing is really texted and nobody is rung. Tap to turn it off.",
        tint = Safety.colors.warn, background = Safety.colors.warnSoft, onAction = onClick,
    )
}

@Composable
private fun ActiveWalkCard(j: uk.jj.imsafe.data.Journey, onOpen: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000) }
    }
    val s = Safety.colors
    val alerting = j.phase != uk.jj.imsafe.data.Phase.WALKING
    val tint = if (alerting) s.alert else Color(0xFF2F80ED)
    val shape = RoundedCornerShape(26.dp)
    val left = ((j.dueAt - now) / 1000).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.22f), s.card)))
            .border(1.dp, tint.copy(alpha = 0.5f), shape).clickable(onClick = onOpen).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(tint.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(if (alerting) Icons.Rounded.WarningAmber else Icons.AutoMirrored.Rounded.DirectionsWalk, null, tint = tint)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when (j.phase) {
                    uk.jj.imsafe.data.Phase.CHECKING -> "Are you OK?"
                    uk.jj.imsafe.data.Phase.ALERTING -> if (j.alertExpiredAt != null) "Alert stopped" else if (j.test) "Practice alert" else "Alert on"
                    else -> if (j.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK) "Lone working"
                    else j.destination?.let { "Walking to ${it.name}" } ?: "Walk me home is on"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                if (alerting) "Tap to open"
                else (if (j.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK) "Check in by " else "Due by ") +
                    "${Templates.clock(j.dueAt)} · ${left / 60} min ${left % 60} s left",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = s.muted)
    }
}

@Composable
private fun StatusCard(problems: List<Problem>, reachable: Int, onNavigate: (String) -> Unit) {
    val blocker = problems.firstOrNull { it.severity == Severity.BLOCKER }
    val s = Safety.colors
    val (tint, soft) = when {
        blocker != null -> s.alert to s.alertSoft
        problems.isNotEmpty() -> s.warn to s.warnSoft
        else -> s.ok to s.okSoft
    }
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(soft, s.card)))
            .border(1.dp, tint.copy(alpha = 0.35f), shape)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(
                    when {
                        blocker != null -> Icons.Rounded.ErrorOutline
                        problems.isNotEmpty() -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.CheckCircle
                    },
                    null, tint = tint, modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        blocker != null -> "Not ready yet"
                        problems.isNotEmpty() -> "Ready, with a note"
                        else -> "Ready"
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    when {
                        blocker != null -> blocker.title
                        reachable == 1 -> "1 contact will hear from you"
                        else -> "$reachable contacts will hear from you"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (problems.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            problems.take(3).forEachIndexed { i, p ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                Notice(
                    p.icon, p.title, p.text,
                    tint = if (p.severity == Severity.BLOCKER) s.alert else s.warn,
                    background = s.cardRaised,
                    action = p.action, onAction = { onNavigate(p.route) },
                )
            }
        }
    }
}

@Composable
private fun ActionTile(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .heightIn(min = 168.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.72f))))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(17.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(18.dp))
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun ContactsStrip(list: List<Contact>, onNavigate: (String) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Safety.colors.card).border(1.dp, Safety.colors.hairline, shape)
            .clickable { onNavigate("contacts") }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (list.isEmpty()) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Safety.colors.cardRaised), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Add your first contact", style = MaterialTheme.typography.titleSmall)
                Text("Someone who'll pick up, day or night.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            }
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                list.take(5).forEach { c ->
                    val ring = when (c.status) {
                        ContactStatus.ACCEPTED -> Safety.colors.ok
                        ContactStatus.DECLINED -> Safety.colors.alert
                        else -> Safety.colors.warn
                    }
                    Box(Modifier.clip(CircleShape).background(Safety.colors.card).padding(2.dp)) {
                        Avatar(c.initials, color = MaterialTheme.colorScheme.onSurface, size = 40.dp, ring = ring)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            val accepted = list.count { it.status == ContactStatus.ACCEPTED }
            Text(
                "$accepted of ${list.size} accepted",
                style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Safety.colors.muted)
    }
}

fun shareSummary(s: Share, outbox: Outbox): Pair<String, Color?> {
    val mainKind = if (s.kind == ShareKind.TAXI) SmsKind.TAXI else SmsKind.PHOTO
    val msgs = outbox.messages.filter { it.shareId == s.id && it.kind == mainKind }
    val ok = msgs.count { it.state == SmsState.SENT || it.state == SmsState.DELIVERED }
    return when {
        s.recovered -> "Found on this phone" to null
        msgs.isEmpty() -> "No contacts" to null
        ok == msgs.size -> (if (ShareStatus.link(s, outbox.messages).second == Tone.GOOD) "Sent with photo link" else "Sent to ${msgs.size}") to null
        msgs.all { it.state == SmsState.TEST } -> "Practice" to null
        msgs.any { it.state == SmsState.NO_PERMISSION } -> "Texts not allowed" to Color.Unspecified
        else -> "$ok of ${msgs.size} sent" to Color.Unspecified
    }
}

fun whenText(time: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = time }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) "Today, ${Templates.clock(time)}"
    else SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK).format(Date(time))
}

@Composable
fun ShareRow(s: Share, outbox: Outbox, onClick: () -> Unit) {
    val (summary, flag) = shareSummary(s, outbox)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val accent = if (s.kind == ShareKind.TAXI) Safety.colors.warn else Safety.colors.alert
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(if (s.kind == ShareKind.TAXI) Icons.Rounded.LocalTaxi else Icons.Rounded.CameraAlt, null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (s.kind == ShareKind.TAXI) "Taxi" + (s.plate?.let { " · $it" } ?: "") else "Photo + location", style = MaterialTheme.typography.titleSmall)
            Text(whenText(s.createdAt), style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
        }
        Text(summary, style = MaterialTheme.typography.labelMedium, color = if (flag != null) Safety.colors.warn else Safety.colors.muted)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Safety.colors.muted)
    }
}
