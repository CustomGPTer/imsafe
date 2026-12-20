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
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Templates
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
    val context = androidx.compose.ui.platform.LocalContext.current

    val bg = when {
        done != Done.NONE -> MaterialTheme.colorScheme.background
        j?.phase == Phase.ALERTING -> Color(0xFF2A0A0C)
        else -> Color(0xFF1F0A0B)
    }
    Box(Modifier.fillMaxSize().background(bg)) {
        when {
            done != Done.NONE -> Finished(done, onClose)
            passed == WalkEngine.CheckOutcome.CHECKED_IN -> CheckedIn(
                nextCheckIn,
                onDone = onClose,
                onEndShift = { WalkEngine.endSafely(context, EndReason.ENDED_BY_USER); done = Done.SHIFT_ENDED },
            )
            passed == WalkEngine.CheckOutcome.CHOOSE && j != null && j.phase == Phase.WALKING -> CheckPassed(
                onEnd = { WalkEngine.endSafely(context, EndReason.ENDED_BY_USER); done = Done.WALK_ENDED },
                onExtend = { m -> WalkEngine.extend(context, m, fromNow = true); onClose() },
            )
            j == null || j.phase == Phase.WALKING || j.phase == Phase.ENDED || j.phase == Phase.DURESS ->
                LaunchedEffect(Unit) { onClose() }
            j.phase == Phase.CHECKING -> Checking(j) { r ->
                val expected = WalkEngine.outcomeFor(j)
                when (r) {
                    PinResult.OK -> {
                        when (WalkEngine.passCheck(context)) {
                            WalkEngine.CheckOutcome.CANCELLED -> done = Done.CHECK_CANCELLED
                            WalkEngine.CheckOutcome.CHECKED_IN -> {
                                nextCheckIn = ImSafeApp.graph.journeys.current?.dueAt ?: 0L
                                passed = WalkEngine.CheckOutcome.CHECKED_IN
                            }
                            WalkEngine.CheckOutcome.CHOOSE -> passed = WalkEngine.CheckOutcome.CHOOSE
                            null -> onClose()
                        }
                    }
                    // Looks exactly like what the right PIN shows, but sends the hidden alert.
                    PinResult.DURESS -> {
                        WalkEngine.duress(context)
                        when (expected) {
                            WalkEngine.CheckOutcome.CANCELLED -> done = Done.CHECK_CANCELLED
                            WalkEngine.CheckOutcome.CHECKED_IN -> {
                                nextCheckIn = System.currentTimeMillis() + j.intervalMinutes.coerceAtLeast(5) * 60_000L
                                passed = WalkEngine.CheckOutcome.CHECKED_IN
                            }
                            WalkEngine.CheckOutcome.CHOOSE -> done = Done.WALK_ENDED
                        }
                    }
                    PinResult.WRONG -> Unit
                }
            }
            j.phase == Phase.ALERTING -> Alerting(j) { r ->
                when (r) {
                    PinResult.OK -> { WalkEngine.cancelAlert(context); done = Done.ALERT_CANCELLED }
                    PinResult.DURESS -> { WalkEngine.duress(context); done = Done.ALERT_CANCELLED }
                    PinResult.WRONG -> Unit
                }
            }
        }
        if (settings.testMode() && done == Done.NONE) {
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
private fun CheckPassed(onEnd: () -> Unit, onExtend: (Int) -> Unit) {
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
        Text("Adding time keeps your walk going.", style = MaterialTheme.typography.bodySmall, color = Light.copy(alpha = 0.7f))
    }
}

@Composable
private fun Alerting(j: Journey, onPin: (PinResult) -> Unit) {
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val msgs = outbox.messages.filter { it.shareId == "walk-" + j.id && (it.kind == SmsKind.ALERT || it.kind == SmsKind.UPDATE) }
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
        Text("Your contacts have been alerted", style = MaterialTheme.typography.headlineMedium, color = Light, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        val calls = ImSafeApp.graph.settings.value.callDuringAlert
        Text(
            (if (calls) "ImSafe is ringing them in turn. " else "") +
                "They'll get your location again in ${nextIn / 60} min ${nextIn % 60} s, until you cancel.",
            style = MaterialTheme.typography.bodyLarge, color = Light.copy(alpha = 0.85f), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0x22FFFFFF)).padding(vertical = 6.dp)) {
            val latest = msgs.groupBy { it.contactId }.mapNotNull { (_, list) -> list.maxByOrNull { it.createdAt } }
            if (latest.isEmpty()) Text("Sending…", color = Light, modifier = Modifier.padding(14.dp))
            latest.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(m.contactName, color = Light, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(
                        when (m.state) {
                            SmsState.DELIVERED -> "Delivered"
                            SmsState.SENT -> "Sent"
                            SmsState.SENDING, SmsState.QUEUED -> "Sending"
                            SmsState.FAILED -> "Retrying"
                            SmsState.NO_PERMISSION -> "Texts not allowed"
                            SmsState.TEST -> "Test - not sent"
                        },
                        color = if (m.state == SmsState.SENT || m.state == SmsState.DELIVERED) Safety.colors.ok else Safety.colors.warn,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Alert started at ${Templates.clock(j.alertStartedAt ?: j.startedAt)}", style = MaterialTheme.typography.bodySmall, color = Light.copy(alpha = 0.7f))
        Spacer(Modifier.height(22.dp))
        if (!showPin) {
            PrimaryButton("I'm OK - cancel the alert", onClick = { showPin = true }, color = Light, contentColor = Color(0xFF2A0A0C))
            Spacer(Modifier.height(10.dp))
            Text(
                "If you're in danger, call 999.",
                style = MaterialTheme.typography.titleSmall, color = Light,
            )
        } else {
            PinPrompt("Enter your PIN", "Your contacts will be told you're OK.", onResult = onPin, textColor = Light)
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
private fun Finished(done: Done, onClose: () -> Unit) {
    LaunchedEffect(done) { delay(4_000); onClose() }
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
                Done.ALERT_CANCELLED -> "Your contacts have been told you're OK."
                Done.CHECK_CANCELLED -> "Nothing was sent."
                else -> "Glad you're safe."
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Close", onClick = onClose, modifier = Modifier.width(200.dp))
    }
}
