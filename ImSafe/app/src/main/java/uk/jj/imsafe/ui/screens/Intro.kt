// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.jj.imsafe.ui.components.Mark
import uk.jj.imsafe.ui.theme.Safety

/**
 * The opening page: the shield draws itself round the pin, a soft pulse goes out,
 * then the name rises in. About 1.7 seconds. A tap skips it.
 */
@Composable
fun IntroScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val draw = remember { Animatable(0f) }
    val pin = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val glow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val finished = remember { booleanArrayOf(false) }
    fun finish() {
        if (!finished[0]) {
            finished[0] = true
            onDone()
        }
    }

    LaunchedEffect(Unit) {
        if (animationsOff) {
            finish(); return@LaunchedEffect
        }
        val g = scope.async { glow.animateTo(1f, tween(900, easing = LinearEasing)) }
        draw.animateTo(1f, tween(720, easing = FastOutSlowInEasing))
        val p = scope.async { pin.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMediumLow)) }
        val r = scope.async { pulse.animateTo(1f, tween(780, easing = FastOutSlowInEasing)) }
        delay(160)
        word.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        p.await(); r.await(); g.await()
        delay(260)
        finish()
    }

    val bg = Color(0xFF0B0D11)
    val red = Safety.colors.alert
    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch { finish() }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Soft red glow behind the mark.
        Canvas(Modifier.size(360.dp).alpha(glow.value * 0.9f)) {
            drawCircle(
                Brush.radialGradient(listOf(red.copy(alpha = 0.22f), Color.Transparent), center = center, radius = size.minDimension / 2),
            )
        }
        // The pulse ring.
        Canvas(Modifier.size(240.dp)) {
            val v = pulse.value
            if (v > 0f && v < 1f) {
                drawCircle(
                    color = red.copy(alpha = (1f - v) * 0.55f),
                    radius = size.minDimension / 2 * (0.42f + 0.58f * v),
                    center = Offset(size.width / 2, size.height / 2),
                    style = Stroke(width = (6f * (1f - v) + 1.5f).dp.toPx()),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Mark(
                size = 112.dp,
                shieldColor = Color(0xFFF4F6F8),
                pinColor = red,
                draw = draw.value,
                pinScale = pin.value,
            )
            Spacer(Modifier.height(26.dp))
            Text(
                "ImSafe",
                modifier = Modifier.graphicsLayer {
                    alpha = word.value
                    translationY = (1f - word.value) * 14.dp.toPx()
                },
                color = Color(0xFFF4F6F8),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Let the right people know.",
                modifier = Modifier.graphicsLayer { alpha = word.value * 0.85f },
                color = Color(0xFF98A2B3),
                style = MaterialTheme.typography.bodyLarge,
                letterSpacing = 0.2.sp,
            )
        }
        Text(
            "Tap to skip",
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp).alpha(word.value * 0.5f),
            color = Color(0xFF98A2B3),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
