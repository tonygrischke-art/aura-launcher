package com.aetheria.aura.avatar

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun AuraOrb(mood: AuraMood, modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "orb").animateFloat(
        0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(if (mood == AuraMood.THINKING) 2000 else 8000, easing = LinearEasing)),
        label = "turn")
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.36f * (1f + 0.03f * sin(turn * 2))
        drawCircle(Brush.radialGradient(
            listOf(Color(0xFFB388FF), Color(0x557C4DFF), Color.Transparent), c, r), r, c)
        val line = Color(0xAA00E5FF)
        for (i in 0 until 6) {
            val w = r * abs(cos(turn + i * PI.toFloat() / 6))
            drawOval(line, Offset(c.x - w, c.y - r), Size(w * 2, r * 2), style = Stroke(2f))
            val y = -r + 2 * r * (i + 0.5f) / 6
            val h = sqrt(r * r - y * y)
            drawOval(line, Offset(c.x - h, c.y + y - h * 0.15f), Size(h * 2, h * 0.3f), style = Stroke(2f))
        }
    }
}
