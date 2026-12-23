// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.tools

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.ThemeChoice
import uk.jj.imsafe.ui.theme.ImSafeTheme
import uk.jj.imsafe.walk.EmergencyActivity
import uk.jj.imsafe.walk.WalkEngine
import kotlin.math.PI
import kotlin.math.sin

/** A loud rising-and-falling siren, made on the phone so it needs no sound file. */
class SirenPlayer {
    private var track: AudioTrack? = null

    fun start() {
        if (track != null) return
        val pcm = samples()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        try {
            t.write(pcm, 0, pcm.size)
            t.setLoopPoints(0, pcm.size, -1)
            t.play()
            track = t
        } catch (_: Exception) {
            t.release()
        }
    }

    fun stop() {
        track?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        track = null
    }

    val playing get() = track != null

    companion object {
        const val RATE = 44_100
        private const val LOW = 650.0
        private const val HIGH = 1_500.0
        private const val HALF_SECONDS = 0.8

        /** One cycle: up from [LOW] to [HIGH] and back, as a hard-clipped wave for loudness. */
        fun samples(): ShortArray {
            val half = (RATE * HALF_SECONDS).toInt()
            val out = ShortArray(half * 2)
            var phase = 0.0
            for (i in out.indices) {
                val x = if (i < half) i.toDouble() / half else (out.size - i).toDouble() / half
                val f = LOW + (HIGH - LOW) * x
                phase += 2 * PI * f / RATE
                if (phase > 2 * PI) phase -= 2 * PI
                val v = (sin(phase) * 1.8).coerceIn(-1.0, 1.0) * 0.92
                out[i] = (v * Short.MAX_VALUE).toInt().toShort()
            }
            return out
        }
    }
}

/** Flashes the camera torch, if the phone has one. */
class Strobe(context: Context) {
    private val cm = context.getSystemService(CameraManager::class.java)
    private val id: String? = try {
        cm?.cameraIdList?.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    } catch (_: Exception) {
        null
    }

    val available get() = id != null

    fun set(on: Boolean) {
        val c = id ?: return
        try {
            cm?.setTorchMode(c, on)
        } catch (_: Exception) {
        }
    }
}

/**
 * The siren screen: full alarm volume, a flashing screen and torch, until you press Stop.
 * It shows over the lock screen. Flashing stays below three flashes a second.
 */
class SirenActivity : FragmentActivity() {
    private val player = SirenPlayer()
    private var strobe: Strobe? = null
    private var strobeJob: Job? = null
    private var savedVolume = -1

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
        val s = ImSafeApp.graph.settings.value
        loud()
        player.start()
        if (s.sirenTorch) {
            strobe = Strobe(this)
            strobeJob = lifecycleScope.launch {
                var on = false
                while (isActive) {
                    on = !on
                    strobe?.set(on)
                    delay(170)
                }
            }
        }
        setContent {
            ImSafeTheme(ThemeChoice.DARK) {
                SirenScreen(
                    flash = s.sirenScreenFlash,
                    onStop = { stopAll(); finish() },
                    onAlert = {
                        WalkEngine.startAlert(applicationContext, Reason.MANUAL)
                        startActivity(Intent(this, EmergencyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                )
            }
        }
    }

    /** Alarm volume to full while the siren plays; put back afterwards. */
    private fun loud() {
        val am = getSystemService(AudioManager::class.java) ?: return
        try {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (_: Exception) {
            savedVolume = -1
        }
    }

    private fun stopAll() {
        player.stop()
        strobeJob?.cancel()
        strobe?.set(false)
        if (savedVolume >= 0) {
            try {
                getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {
            }
            savedVolume = -1
        }
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }
}

/** What has really happened to the alert so far. */
@Composable
private fun alertWords(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val journeys by ImSafeApp.graph.journeys.flow.collectAsStateWithLifecycle()
    val outbox by ImSafeApp.graph.outbox.flow.collectAsStateWithLifecycle()
    val j = journeys.current?.takeIf { it.phase == uk.jj.imsafe.data.Phase.ALERTING }
    return remember(j, outbox) { if (j == null) "Alert cancelled" else uk.jj.imsafe.walk.AlertStatus.now(context, j).headline }
}

@Composable
fun SirenScreen(flash: Boolean, onStop: () -> Unit, onAlert: () -> Unit) {
    var bright by remember { mutableStateOf(false) }
    var alerted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(flash) {
        if (!flash) return@LaunchedEffect
        while (true) {
            bright = !bright; delay(400)
        }
    }
    val bg = if (flash && bright) Color(0xFFFFF1F1) else Color(0xFFD7262B)
    val fg = if (flash && bright) Color(0xFFB0141A) else Color.White
    Box(Modifier.fillMaxSize().background(bg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.Campaign, null, tint = fg, modifier = Modifier.size(84.dp))
            Spacer(Modifier.height(12.dp))
            Text("HELP", style = MaterialTheme.typography.displayLarge, color = fg)
            Spacer(Modifier.height(8.dp))
            Text(
                "This phone is sounding an alarm.\nIf you can help, please call 999.",
                style = MaterialTheme.typography.titleMedium, color = fg, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(48.dp))
            Box(
                Modifier.size(170.dp).clip(CircleShape).background(Color(0xFF14171A)).clickable(role = Role.Button, onClick = onStop),
                contentAlignment = Alignment.Center,
            ) {
                Text("STOP", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                if (alerted) alertWords() else "Alert my contacts too",
                style = MaterialTheme.typography.titleSmall, color = Color.White, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(0.8f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF14171A))
                    .clickable(enabled = !alerted, role = Role.Button) { alerted = true; onAlert() }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            )
        }
    }
}
