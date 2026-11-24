package com.example.armcontrol.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
public fun PanTiltPad(
    x: Float,
    y: Float,
    onDrag: (fx: Float, fy: Float) -> Unit,
    onReset: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val face = scheme.surfaceVariant
    val line = scheme.outline
    val accent = scheme.primary

    Box(
        modifier = Modifier
            .size(280.dp)
            .pointerInput(Unit, {
                detectDragGestures(
                    onDragEnd = onReset,
                    onDragCancel = onReset,
                    onDrag = { change, _ ->
                        change.consume()
                        val fx = (change.position.x / size.width).coerceIn(0f, 1f)
                        val fy = (change.position.y / size.height).coerceIn(0f, 1f)
                        onDrag(fx, fy)
                    }
                )
            })
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.width / 2
            val c = center

            // Dish
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(face.copy(alpha = 0.35f), face),
                    center = c,
                    radius = radius
                ),
                radius = radius,
                center = c
            )
            drawCircle(color = line.copy(alpha = 0.6f), radius = radius - 1f, center = c, style = Stroke(width = 3f))

            // Range rings
            drawCircle(color = line.copy(alpha = 0.25f), radius = radius * 2f / 3f, center = c, style = Stroke(width = 1.5f))
            drawCircle(color = line.copy(alpha = 0.25f), radius = radius / 3f, center = c, style = Stroke(width = 1.5f))

            // Tick marks every 15 degrees, longer every 45
            for (deg in 0 until 360 step 15) {
                val a = Math.toRadians(deg.toDouble())
                val len = if (deg % 90 == 0) 18f else if (deg % 45 == 0) 12f else 7f
                val dx = cos(a).toFloat()
                val dy = sin(a).toFloat()
                drawLine(
                    color = line.copy(alpha = if (deg % 90 == 0) 0.8f else 0.45f),
                    start = Offset(c.x + dx * (radius - 6f), c.y + dy * (radius - 6f)),
                    end = Offset(c.x + dx * (radius - 6f - len), c.y + dy * (radius - 6f - len)),
                    strokeWidth = if (deg % 90 == 0) 3f else 2f,
                    cap = StrokeCap.Round
                )
            }

            // Crosshair
            drawLine(
                color = line.copy(alpha = 0.3f),
                start = Offset(c.x, 24f),
                end = Offset(c.x, size.height - 24f),
                strokeWidth = 1.5f
            )
            drawLine(
                color = line.copy(alpha = 0.3f),
                start = Offset(24f, c.y),
                end = Offset(size.width - 24f, c.y),
                strokeWidth = 1.5f
            )

            // Handle
            val handleCenter = Offset(x = x * size.width, y = y * size.height)
            drawLine(
                color = accent.copy(alpha = 0.5f),
                start = c,
                end = handleCenter,
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            drawCircle(color = line, radius = 6f, center = c)
            drawCircle(color = accent.copy(alpha = 0.22f), radius = 84f, center = handleCenter)
            drawCircle(color = accent, radius = 46f, center = handleCenter)
            drawCircle(color = Color.White, radius = 46f, center = handleCenter, style = Stroke(width = 4f))
            drawCircle(color = Color.White.copy(alpha = 0.85f), radius = 6f, center = handleCenter)
        }
    }
}
