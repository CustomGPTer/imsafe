// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long after a first accessibility tap a second one confirms it. */
private const val CONFIRM_MS = 8_000L

/**
 * A button that only acts after being held for [holdMillis], filling up as you hold it.
 * Stops things like alerts going off by an accidental tap.
 *
 * The hold is timed by the clock, not by the animation, so it's always the same length whatever
 * the phone's animation settings are. Screen readers can't hold, so there it takes two taps.
 */
@Composable
fun HoldButton(
    text: String,
    holdingText: String,
    color: Color,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    holdMillis: Int = 2_000,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var confirming by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.18f))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (confirming) liveRegion = LiveRegionMode.Assertive
                onClick(label = if (confirming) "confirm" else text) {
                    if (confirming) {
                        confirming = false
                        done()
                    } else {
                        confirming = true
                        scope.launch { delay(CONFIRM_MS); confirming = false }
                    }
                    true
                }
            }
            .pointerInput(holdMillis) {
                detectTapGestures(onPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val job = scope.launch {
                        // The bar follows the frames; only the wait decides when it's been held long enough.
                        val bar = launch {
                            val from = withFrameMillis { it }
                            while (true) withFrameMillis { progress = ((it - from).toFloat() / holdMillis).coerceIn(0.001f, 1f) }
                        }
                        delay(holdMillis.toLong())
                        bar.cancel()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        done()
                        progress = 0f
                    }
                    tryAwaitRelease()
                    if (job.isActive) {
                        job.cancel()
                        progress = 0f
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(color))
        }
        Text(
            if (confirming) "Tap again to confirm" else if (progress > 0f) holdingText else text,
            style = MaterialTheme.typography.labelLarge,
            color = if (progress > 0.5f) Color.White else textColor,
            modifier = Modifier.padding(16.dp),
        )
    }
}
