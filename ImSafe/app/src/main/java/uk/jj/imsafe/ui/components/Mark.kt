// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shield and pin paths in a 108 x 108 box, the same shapes as the app icon. */
object MarkPaths {
    fun shield() = Path().apply {
        moveTo(54f, 27.5f)
        lineTo(75.5f, 35.8f)
        lineTo(75.5f, 53.5f)
        cubicTo(75.5f, 66.8f, 66.6f, 76.3f, 54f, 81.5f)
        cubicTo(41.4f, 76.3f, 32.5f, 66.8f, 32.5f, 53.5f)
        lineTo(32.5f, 35.8f)
        close()
    }

    fun pin() = Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(54f, 65f)
        cubicTo(54f, 65f, 45.5f, 57.2f, 45.5f, 50.5f)
        cubicTo(45.5f, 45.8f, 49.3f, 42f, 54f, 42f)
        cubicTo(58.7f, 42f, 62.5f, 45.8f, 62.5f, 50.5f)
        cubicTo(62.5f, 57.2f, 54f, 65f, 54f, 65f)
        close()
        moveTo(54f, 47.2f)
        cubicTo(55.8f, 47.2f, 57.3f, 48.7f, 57.3f, 50.5f)
        cubicTo(57.3f, 52.3f, 55.8f, 53.8f, 54f, 53.8f)
        cubicTo(52.2f, 53.8f, 50.7f, 52.3f, 50.7f, 50.5f)
        cubicTo(50.7f, 48.7f, 52.2f, 47.2f, 54f, 47.2f)
        close()
    }
}

/**
 * The ImSafe mark. [draw] runs the shield outline from 0 to 1, [pinScale] grows the pin,
 * so the same drawing works for the opening animation and as a still logo.
 */
@Composable
fun Mark(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    shieldColor: Color,
    pinColor: Color,
    draw: Float = 1f,
    pinScale: Float = 1f,
    fillAlpha: Float = 0.08f,
) {
    val shield = remember { MarkPaths.shield() }
    val pin = remember { MarkPaths.pin() }
    val measure = remember { PathMeasure().apply { setPath(shield, false) } }
    val partial = remember { Path() }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 54f
        // Content spans roughly 28..82 in the 108 box; centre it in the canvas.
        translate(left = -27f * s, top = -27f * s) {
            scale(s, s, pivot = Offset.Zero) {
                if (fillAlpha > 0f && draw >= 1f) drawPath(shield, shieldColor.copy(alpha = fillAlpha))
                partial.reset()
                val len = measure.length
                if (draw >= 1f) partial.addPath(shield)
                else if (draw > 0f) measure.getSegment(0f, len * draw, partial, true)
                drawPath(partial, shieldColor, style = Stroke(width = 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (pinScale > 0f) {
                    scale(pinScale, pinScale, pivot = Offset(54f, 55f)) { drawPath(pin, pinColor) }
                }
            }
        }
    }
}
