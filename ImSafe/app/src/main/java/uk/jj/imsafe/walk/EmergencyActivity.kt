// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.ui.components.PinPrompt
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.ui.theme.Safety
import kotlin.math.ceil

/**
 * The "Are you OK?" check and the alert screen. Shows over the lock screen and turns the screen on.
 */
class EmergencyActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
            ImSafeTheme(settings.theme) { EmergencyScreen(onClose = { finish() }) }
        }
    }
}

private enum class Done { NONE, WALK_ENDED, ALERT_CANCELLED, CHECK_CANCELLED, SHIFT_ENDED }

@Composable
fun EmergencyScreen(onClose: () -> Unit) {
    val state by ImSafeApp.graph.journeys.flow.collectAsStateWithLifecycle()
    val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
    val j = state.current
    var done by rememberSaveable { mutableStateOf(Done.NONE) }
    var passed by rememberSaveable { mutableStateOf<WalkEngine.CheckOutcome?>(null) }
    var nextCheckIn by rememberSaveable { mutableLongStateOf(0L) }
    // Who needed telling that an alert is off, and which texts did it, for the last screen.
    var toldIds by rememberSaveable { mutableStateOf("") }
    var cancelled by rememberSaveable { mutableStateOf<String?>(null) }
    var cancelledWith by rememberSaveable { mutableStateOf(SmsKind.ALL_CLEAR) }
    val context = androidx.compose.ui.platform.LocalContext.current

    val bg = when {
        done != Done.NONE -> MaterialTheme.colorScheme.background
        j?.phase == Phase.ALERTING -> Color(0xFF2A0A0C)
        else -> Color(0xFF1F0A0B)
    }
    Box(Modifier.fillMaxSize().background(bg)) {
        when {
            done != Done.NONE -> {
                val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
                val words = cancelled?.let {
                    AlertStatus.afterCancel(toldIds.split(',').filter { id -> id.isNotEmpty() }.toSet(), it, cancelledWith, outbox.messages)
                }
                Finished(done, words, onClose)
            }
            passed == WalkEngine.CheckOutcome.CHECKED_IN -> CheckedIn(
                nextCheckIn,
                onDone = onClose,
                onEndShift = { WalkEngine.endSafely(context, EndReason.ENDED_BY_USER); done = Done.SHIFT_ENDED },
            )
            passed == WalkEngine.CheckOutcome.CHOOSE && j != null && j.phase == Phase.WALKING -> CheckPassed(
                j,
                onEnd = { WalkEngine.endSafely(context, EndReason.ENDED_BY_USER); done = Done.WALK_ENDED },
                onExtend = { m -> WalkEngine.extend(context, m); onClose() },
            )
            j == null || j.phase == Phase.WALKING || j.phase == Phase.ENDED || j.phase == Phase.DURESS ->
                LaunchedEffect(Unit) { onClose() }
            j.phase == Phase.CHECKING -> Checking(j) { r ->
                if (r == PinResult.WRONG) return@Checking
                // Both PINs go through the same steps from here on. The danger PIN also sends the hidden alert.
                val outcome = if (r == PinResult.OK) WalkEngine.passCheck(context) else WalkEngine.duress(context)
                when (outcome) {
                    WalkEngine.CheckOutcome.CANCELLED -> done = Done.CHECK_CANCELLED
                    WalkEngine.CheckOutcome.CHECKED_IN -> {
                        nextCheckIn = ImSafeApp.graph.journeys.current?.dueAt ?: 0L
                        passed = WalkEngine.CheckOutcome.CHECKED_IN
                    }
                    WalkEngine.CheckOutcome.CHOOSE -> passed = WalkEngine.CheckOutcome.CHOOSE
                    null -> onClose()
                }
            }
            j.phase == Phase.ALERTING -> Alerting(
                j,
                onPin = { r ->
                    if (r == PinResult.WRONG) return@Alerting
                    toldIds = AlertStatus.reached(j, ImSafeApp.graph.outbox.all).joinToString(",")
                    cancelled = WalkEngine.shareId(j)
                    cancelledWith = if (r == PinResult.OK) SmsKind.ALL_CLEAR else SmsKind.DURESS
                    if (r == PinResult.OK) WalkEngine.cancelAlert(context) else WalkEngine.duress(context)
                    done = Done.ALERT_CANCELLED
                },
                onAgain = { WalkEngine.startAlert(context, Reason.MANUAL) },
            )
        }
        if (j?.test == true && done == Done.NONE) {
            Text(
                "TEST MODE · nothing is really sent",
                style = MaterialTheme.typography.labelMedium, color = Color(0xFF1A1300),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 6.dp)
                    .clip(CircleShape).background(Safety.colors.warn).padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

private val Light = Color(0xFFF4F6F8)

@Composable
private fun secondsLeft(until: Long?): Int {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) {
        while (true) {
            now = System.currentTimeMillis(); delay(250)
        }
    }
    return if (until == null) 0 else ceil((until - now).coerceAtLeast(0) / 1000.0).toInt()
}

private fun reasonLine(r: Reason?) = when (r) {
    Reason.STOPPED -> "You haven't moved for a while."
    Reason.OFF_ROUTE -> "You seem to have gone off your route."
    Reason.HOLD_RELEASED -> "You let go of the screen."
    Reason.PANIC -> "A panic trigger went off."
    Reason.CHECK_IN -> "It's time to check in."
    Reason.FALL -> "It looks like you may have fallen."
    Reason.LOST_LOCATION -> "ImSafe can't find where you are, so it can't tell if you're moving."
    else -> "Your walk timer has run out."
}

@Composable
private fun Checking(j: Journey, onPin: (PinResult) -> Unit) {
    val left = secondsLeft(j.checkEndsAt)
    val st = ImSafeApp.graph.settings.value
    val total = (if (j.reason == Reason.PANIC) st.panicCountdown else st.checkSeconds).coerceAtLeast(1)
    val pulse = rememberInfiniteTransition(label = "pulse")
    val p by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(18.dp))
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            val red = Safety.colors.alert
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(red.copy(alpha = (1f - p) * 0.35f), radius = size.minDimension / 2 * (0.7f + 0.3f * p))
                drawArc(
                    Color.White.copy(alpha = 0.15f), 0f, 360f, false,
                    topLeft = Offset(12f, 12f), size = androidx.compose.ui.geometry.Size(size.width - 24f, size.height - 24f),
                    style = Stroke(10.dp.toPx()),
                )
                drawArc(
                    red, -90f, 360f * left / total, false,
                    topLeft = Offset(12f, 12f), size = androidx.compose.ui.geometry.Size(size.width - 24f, size.height - 24f),
                    style = Stroke(10.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            Text("$left", style = MaterialTheme.typography.displayMedium, color = Light)
        }
        Spacer(Modifier.height(10.dp))
        Text("Are you OK?", style = MaterialTheme.typography.displaySmall, color = Light)
        Spacer(Modifier.height(4.dp))
        Text(
            reasonLine(j.reason) + " Enter your PIN, or your contacts will be alerted in $left seconds.",
            style = MaterialTheme.typography.bodyLarge, color = Light.copy(alpha = 0.85f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        PinPrompt("Enter your PIN", "To show you're OK", onResult = onPin, textColor = Light)
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun CheckPassed(j: Journey, onEnd: () -> Unit, onExtend: (Int) -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(14.dp))
        Text("Thanks. What now?", style = MaterialTheme.typography.headlineMedium, color = Light)
        Spacer(Modifier.height(24.dp))
        PrimaryButton("I'm there - end my walk", onClick = onEnd, color = Safety.colors.ok, contentColor = Safety.colors.onOk)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(5, 10, 15).forEach { m ->
                SecondaryButton("+$m min", onClick = { onExtend(m) }, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (j.graceOnly) "Your time had run out, so +10 min makes it due by ${Templates.clock(WalkEngine.dueIfExtended(j, 10))}."
            else "Still due by ${Templates.clock(j.dueAt)}. +10 min makes it ${Templates.clock(WalkEngine.dueIfExtended(j, 10))}.",
            style = MaterialTheme.typography.bodySmall, color = Light.copy(alpha = 0.7f), textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Alerting(j: Journey, onPin: (PinResult) -> Unit, onAgain: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val contacts by ImSafeApp.graph.contacts.flow.collectAsStateWithLifecycle()
    val summary = remember(j, outbox, contacts) { AlertStatus.now(context, j) }
    val nextIn = secondsLeft(j.nextRoundAt)
    var showPin by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        Box(Modifier.size(84.dp).clip(CircleShape).background(Safety.colors.alert), contentAlignment = Alignment.Center) {
            Text("!", style = MaterialTheme.typography.displayMedium, color = Color.White)
        }
        Spacer(Modifier.height(16.dp))
        Text(summary.headline, style = MaterialTheme.typography.headlineMedium, color = Light, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        val again = j.alertExpiredAt == null && j.alertRound > 0 && j.nextRoundAt != null && summary.rows.isNotEmpty()
        Text(
            listOf(
                summary.detail,
                if (again) "The next update goes in ${nextIn / 60} min ${nextIn % 60} s, until you cancel." else "",
            ).filter { it.isNotEmpty() }.joinToString(" "),
            style = MaterialTheme.typography.bodyLarge, color = Light.copy(alpha = 0.85f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0x22FFFFFF)).padding(vertical = 6.dp)) {
            if (summary.rows.isEmpty()) Text(
                if (contacts.contacts.reachable().isEmpty()) "No contacts" else "Getting ready to text…",
                color = Light, modifier = Modifier.padding(14.dp),
            )
            summary.rows.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(m.name, color = Light, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(
                        m.status,
                        color = if (m.good) Safety.colors.ok else Safety.colors.warn,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Alert started at ${Templates.clock(j.alertStartedAt ?: j.startedAt)}", style = MaterialTheme.typography.bodySmall, color = Light.copy(alpha = 0.7f))
        Spacer(Modifier.height(22.dp))
        if (j.alertExpiredAt != null && !showPin) {
            uk.jj.imsafe.ui.components.HoldButton("Hold to send a new alert", "Keep holding…", Safety.colors.alert, onDone = onAgain, textColor = Light)
            Spacer(Modifier.height(12.dp))
        }
        if (!showPin) {
            PrimaryButton("I'm OK - cancel the alert", onClick = { showPin = true }, color = Light, contentColor = Color(0xFF2A0A0C))
            Spacer(Modifier.height(10.dp))
            Text(
                "If you're in danger, call 999.",
                style = MaterialTheme.typography.titleSmall, color = Light,
            )
        } else {
            PinPrompt("Enter your PIN", "Anyone who was alerted will be told you're OK.", onResult = onPin, textColor = Light)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CheckedIn(next: Long, onDone: () -> Unit, onEndShift: () -> Unit) {
    LaunchedEffect(Unit) { delay(8_000); onDone() }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(14.dp))
        Text("Checked in", style = MaterialTheme.typography.headlineMedium, color = Light)
        Spacer(Modifier.height(6.dp))
        Text(
            "Next check-in at ${Templates.clock(next)}.",
            style = MaterialTheme.typography.bodyLarge, color = Light.copy(alpha = 0.85f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Done", onClick = onDone, color = Safety.colors.ok, contentColor = Safety.colors.onOk)
        Spacer(Modifier.height(12.dp))
        SecondaryButton("End my shift", onClick = onEndShift)
    }
}

@Composable
private fun Finished(done: Done, cancelWords: String?, onClose: () -> Unit) {
    // Longer when there's something to read about who has been told.
    LaunchedEffect(done) { delay(if (cancelWords != null) 8_000 else 4_000); onClose() }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Safety.colors.okSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok, modifier = Modifier.size(54.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            when (done) {
                Done.ALERT_CANCELLED -> "Alert cancelled"
                Done.CHECK_CANCELLED -> "Cancelled"
                Done.SHIFT_ENDED -> "Shift ended"
                else -> "Walk ended"
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when (done) {
                Done.ALERT_CANCELLED -> cancelWords.orEmpty()
                Done.CHECK_CANCELLED -> "Nothing was sent."
                else -> "Glad you're safe."
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Close", onClick = onClose, modifier = Modifier.width(200.dp))
    }
}
