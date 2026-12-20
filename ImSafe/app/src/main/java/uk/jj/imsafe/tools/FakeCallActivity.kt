// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.tools

import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.MicOff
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.ui.theme.ImSafeTheme

/**
 * The pretend call screen. It deliberately looks like a plain phone call, with nothing to say
 * it comes from ImSafe.
 */
class FakeCallActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null
    private var vibrating = false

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
        // The notification's own ring stops here; this screen rings instead until it's answered.
        FakeCall.stopRinging(this)
        val answered = intent?.getBooleanExtra(EXTRA_ANSWER, false) == true
        if (!answered && savedInstanceState == null) startRinging()
        val name = ImSafeApp.graph.settings.value.fakeCallerName.ifBlank { "Mum" }
        setContent {
            ImSafeTheme(ThemeChoice.DARK) {
                PretendCallScreen(
                    name = name,
                    startAnswered = answered,
                    onAnswer = { stopRinging() },
                    onEnd = { stopRinging(); finish() },
                )
            }
        }
    }

    private fun startRinging() {
        try {
            ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        } catch (_: Exception) {
            ringtone = null
        }
        vibrator()?.let {
            it.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 1000, 1000), 0))
            vibrating = true
        }
    }

    private fun stopRinging() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        if (vibrating) vibrator()?.cancel()
        vibrating = false
    }

    private fun vibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
    else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ANSWER = "answer"
    }
}

private val CallText = Color(0xFFF2F4F7)

@Composable
fun PretendCallScreen(name: String, startAnswered: Boolean, onAnswer: () -> Unit, onEnd: () -> Unit) {
    var answeredAt by rememberSaveable { mutableLongStateOf(if (startAnswered) System.currentTimeMillis() else 0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis(); delay(500)
        }
    }
    // An unanswered call stops ringing after 40 seconds, like a real one.
    LaunchedEffect(answeredAt) { if (answeredAt == 0L) { delay(40_000); onEnd() } }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B2733), Color(0xFF0B1016)))),
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(70.dp))
            Text(
                if (answeredAt == 0L) "Incoming call" else elapsed(now - answeredAt),
                style = MaterialTheme.typography.bodyLarge, color = CallText.copy(alpha = 0.75f),
            )
            Spacer(Modifier.height(10.dp))
            Text(name, fontSize = 38.sp, fontWeight = FontWeight.Normal, color = CallText)
            Spacer(Modifier.height(6.dp))
            Text("Mobile", style = MaterialTheme.typography.bodyMedium, color = CallText.copy(alpha = 0.6f))
            Spacer(Modifier.height(40.dp))
            Box(
                Modifier.size(116.dp).clip(CircleShape).background(Color(0xFF3B5368)),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.trim().take(1).uppercase(), fontSize = 48.sp, color = CallText)
            }
            Spacer(Modifier.weight(1f))
            if (answeredAt == 0L) {
                Row(Modifier.fillMaxWidth().padding(bottom = 56.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RoundCallButton(Icons.Rounded.CallEnd, "Decline", Color(0xFFE5484D), pulse = false, onClick = onEnd)
                    RoundCallButton(Icons.Rounded.Call, "Answer", Color(0xFF30A46C), pulse = true, onClick = {
                        answeredAt = System.currentTimeMillis(); onAnswer()
                    })
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallCallButton(Icons.Rounded.MicOff, "Mute")
                    SmallCallButton(Icons.Rounded.Dialpad, "Keypad")
                    SmallCallButton(Icons.AutoMirrored.Rounded.VolumeUp, "Speaker")
                }
                Spacer(Modifier.height(44.dp))
                RoundCallButton(Icons.Rounded.CallEnd, "End call", Color(0xFFE5484D), pulse = false, onClick = onEnd)
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

private fun elapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(java.util.Locale.UK, "%d:%02d", s / 60, s % 60)
}

@Composable
private fun RoundCallButton(icon: ImageVector, label: String, color: Color, pulse: Boolean, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "ring")
    val p by t.animateFloat(1f, if (pulse) 1.08f else 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")
    // The whole button and its label can be tapped, as on a real call screen.
    Column(
        Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(76.dp).scale(p).clip(CircleShape).background(color),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = CallText)
    }
}

@Composable
private fun SmallCallButton(icon: ImageVector, label: String) {
    var on by remember { mutableStateOf(false) }
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Switch) { on = !on }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(if (on) CallText else Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (on) Color(0xFF0B1016) else CallText, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = CallText.copy(alpha = 0.8f))
    }
}
