package com.aetheria.aura.avatar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Horizon Rift palette (from the approved mockup architecture set)
private val RiftCyan = Color(0xFF38BDF8)
private val RiftCyanHi = Color(0xFF67E5F9)
private val RiftViolet = Color(0xFF818CF8)
private val RiftGold = Color(0xFFFBBF24)
private val RiftIndigo = Color(0xFF6366F1)
private val RiftMint = Color(0xFF00F5D4)
private val RiftAmber = Color(0xFFF59E0B)

/**
 * The Horizon Rift: one luminous fissure carrying all six moods.
 * idle = slow micro-breath; listening = plucked filaments; thinking = plasma canyon;
 * speaking = syllable shockwaves; seeing = vertical laser scanner + bezel brackets;
 * sleeping = amber ember. Pointer position ripples the line.
 */
@Composable
fun RiftCanvas(mood: AuraMood, speakingEnergy: Float = 0f, modifier: Modifier = Modifier) {
    val wIdle by animateFloatAsState(if (mood == AuraMood.IDLE) 1f else 0f, tween(430), label = "wIdle")
    val wListen by animateFloatAsState(if (mood == AuraMood.LISTENING) 1f else 0f, tween(430), label = "wListen")
    val wThink by animateFloatAsState(if (mood == AuraMood.THINKING) 1f else 0f, tween(430), label = "wThink")
    val wSpeak by animateFloatAsState(
        if (mood == AuraMood.SPEAKING) 1f else 0f,
        tween(430),
        label = "wSpeak"
    )
    val wSee by animateFloatAsState(if (mood == AuraMood.SEEING) 1f else 0f, tween(430), label = "wSee")
    val wSleep by animateFloatAsState(if (mood == AuraMood.SLEEPING) 1f else 0f, tween(430), label = "wSleep")

    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = (now - last) / 1_000_000_000f
                    t = (t + dt) % 1000f
                }
                last = now
            }
        }
    }

    var ptr by remember { mutableStateOf(Offset.Zero) }
    Canvas(
        modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    event.changes.lastOrNull()?.let { ptr = it.position }
                }
            }
        }
    ) {
        drawRift(
            t = t,
            ptr = ptr,
            wIdle = wIdle,
            wListen = wListen,
            wThink = wThink,
            wSpeak = wSpeak,
            wSee = wSee,
            wSleep = wSleep,
            energy = speakingEnergy
        )
    }
}

private fun DrawScope.drawRift(
    t: Float,
    ptr: Offset,
    wIdle: Float,
    wListen: Float,
    wThink: Float,
    wSpeak: Float,
    wSee: Float,
    wSleep: Float,
    energy: Float
) {
    val W = size.width
    val H = size.height
    val cx = W * 0.5f
    val cy = H * 0.41f
    val margin = 18.dp.toPx()
    val span = W - margin * 2
    val steps = 110

    fun riftY(x: Float, u: Float, sideSign: Float): Float {
        val env = sin(u * PI.toFloat())
        var y = cy + sin(u * 6 + t * 1.6f) * 1.4f * env * wIdle
        y += sin(u * 18 - t * 11) * cos(u * 7 + t * 6) * 12f * env * wListen
        y += sideSign * (wThink * 34f + energy * 8f * wSpeak) * env
        val distCenter = abs(u - 0.5f) * 2f
        y += sin(distCenter * 16 - t * 12) * (4f + energy * 11f) * (1f - distCenter) * wSpeak
        val dx = x - ptr.x
        val dy = cy - ptr.y
        val pDist = hypot(dx, dy)
        if (pDist < 95f) {
            val pull = 1f - pDist / 95f
            y += sin(pDist * 0.25f - t * 8) * 9f * pull + (ptr.y - cy) * 0.18f * pull
        }
        return y
    }

    fun envOf(u: Float) = sin(u * PI.toFloat())

    // --- SLEEPING: single amber ember pinpoint ---
    if (wSleep > 0.05f) {
        val emberAlpha = (0.35f + 0.25f * sin(t * 1.6f)) * wSleep
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(RiftAmber.copy(alpha = emberAlpha), Color.Transparent),
                center = Offset(cx, cy),
                radius = 24.dp.toPx()
            ),
            radius = 24.dp.toPx(),
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0xFFFBBF24).copy(alpha = emberAlpha * 1.5f),
            radius = 1.5.dp.toPx(),
            center = Offset(cx, cy)
        )
    }

    // --- SEEING: vertical laser scanner + bezel corner brackets ---
    if (wSee > 0.02f) {
        val sa = wSee
        val scanX = 24f + ((sin(t * 1.45f) + 1f) * 0.5f) * (W - 48f)
        val dir = if (cos(t * 1.45f) >= 0f) -1f else 1f
        val trailW = 75f

        // trailing phosphor wash
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    RiftMint.copy(alpha = 0.22f * sa),
                    Color.Transparent
                ),
                startX = scanX,
                endX = scanX + dir * trailW
            ),
            topLeft = Offset(minOf(scanX, scanX + dir * trailW), 42f),
            size = androidx.compose.ui.geometry.Size(trailW, H - 195f)
        )

        // razor beam: wide soft glow under a sharp mint line
        drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, RiftMint.copy(alpha = 0.45f * sa), Color.Transparent),
                startY = 46f,
                endY = H - 155f
            ),
            start = Offset(scanX, 46f),
            end = Offset(scanX, H - 155f),
            strokeWidth = 6f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = RiftCyanHi.copy(alpha = 0.9f * sa),
            start = Offset(scanX, 46f),
            end = Offset(scanX, H - 155f),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round
        )

        // optical tick marks along the beam
        var ty = 90f
        while (ty < H - 180f) {
            drawRect(
                color = Color(0xFFE0F8FF).copy(alpha = 0.85f * sa),
                topLeft = Offset(scanX - 4f, ty),
                size = androidx.compose.ui.geometry.Size(8f, 1f)
            )
            ty += 68f
        }

        // bezel viewfinder brackets (four corners)
        val m = 14f
        val len = 34f
        val cr = 26f
        val bracket = Color(0xFF00F5D4)
        val lw = 2.2f
        // top-left
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m, m + len), Offset(m, m + cr), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m, m + cr), Offset(m + cr, m), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m + cr, m), Offset(m + len, m), lw.dp.toPx(), StrokeCap.Round)
        // top-right
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m - len, m), Offset(W - m - cr, m), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m - cr, m), Offset(W - m, m + cr), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m, m + cr), Offset(W - m, m + len), lw.dp.toPx(), StrokeCap.Round)
        // bottom-left
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m, H - m - len), Offset(m, H - m - cr), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m, H - m - cr), Offset(m + cr, H - m), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(m + cr, H - m), Offset(m + len, H - m), lw.dp.toPx(), StrokeCap.Round)
        // bottom-right
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m - len, H - m), Offset(W - m - cr, H - m), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m - cr, H - m), Offset(W - m, H - m - cr), lw.dp.toPx(), StrokeCap.Round)
        drawLine(bracket.copy(alpha = 0.88f * sa), Offset(W - m, H - m - cr), Offset(W - m, H - m - len), lw.dp.toPx(), StrokeCap.Round)
        // edge scale ticks
        var sy = 140f
        while (sy < H - 180f) {
            drawLine(RiftCyan.copy(alpha = 0.42f * sa), Offset(m, sy), Offset(m + 6f, sy), 1f, StrokeCap.Round)
            drawLine(RiftCyan.copy(alpha = 0.42f * sa), Offset(W - m, sy), Offset(W - m - 6f, sy), 1f, StrokeCap.Round)
            sy += 44f
        }
    }

    val horizonVis = (1f - wSee * 0.88f) * (1f - wSleep * 0.85f)
    if (horizonVis <= 0.01f) return

    val canyonOpen = wThink * 34f + energy * 8f * wSpeak

    // --- THINKING: open the plasma canyon inside the rift ---
    if (wThink > 0.04f && canyonOpen > 0.5f) {
        val canyon = Path().apply {
            moveTo(margin, cy)
            for (i in 0..steps) {
                val u = i / steps.toFloat()
                val x = margin + u * span
                val yTop = cy - canyonOpen * envOf(u) * (0.85f + 0.15f * sin(u * 14 - t * 6))
                lineTo(x, yTop)
            }
            for (i in steps downTo 0) {
                val u = i / steps.toFloat()
                val x = margin + u * span
                val yBot = cy + canyonOpen * envOf(u) * (0.85f + 0.15f * cos(u * 14 + t * 6))
                lineTo(x, yBot)
            }
            close()
        }
        drawPath(
            path = canyon,
            brush = Brush.verticalGradient(
                colors = listOf(
                    RiftViolet.copy(alpha = 0.72f),
                    RiftGold.copy(alpha = 0.58f),
                    RiftIndigo.copy(alpha = 0.72f)
                ),
                startY = cy - canyonOpen,
                endY = cy + canyonOpen
            )
        )
        // swirling neural lattice inside the canyon
        clipPath(canyon) {
            for (k in -4..4) {
                val lat = Path().apply {
                    for (i in 0..40) {
                        val u = i / 40.toFloat()
                        val x = margin + u * span
                        val y = cy + sin(u * 10 + t * 5 + k) * (canyonOpen * 0.75f)
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                }
                drawPath(
                    path = lat,
                    color = Color(0xFFFEF3C7).copy(alpha = 0.45f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }

    // --- LISTENING: vertical cyan filaments bleeding up from the line ---
    if (wListen > 0.04f) {
        for (f in 0 until 18) {
            val u = (f + 0.5f) / 18f
            val fx = margin + u * span
            val amp = abs(sin(t * 7f + f * 1.3f) * cos(t * 4.5f - f)) * 68f * wListen
            if (amp < 0.5f) continue
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        RiftCyanHi.copy(alpha = 0.65f * wListen),
                        RiftCyan.copy(alpha = 0f)
                    ),
                    startY = cy,
                    endY = cy - amp
                ),
                start = Offset(fx, cy),
                end = Offset(fx, cy - amp),
                strokeWidth = 1.3.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }

    // --- MAIN HORIZON THREAD ---
    val linePath = Path().apply {
        for (i in 0..steps) {
            val u = i / steps.toFloat()
            val x = margin + u * span
            val y = riftY(x, u, if (wThink > 0.08f) -1f else 0f)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
    val linePathLower = if (wThink > 0.08f) {
        Path().apply {
            for (i in 0..steps) {
                val u = i / steps.toFloat()
                val x = margin + u * span
                val y = riftY(x, u, 1f)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
    } else null

    val coreBrush = Brush.horizontalGradient(
        colors = if (wThink > 0.4f) listOf(
            RiftViolet.copy(alpha = 0f),
            RiftGold.copy(alpha = 0.85f),
            RiftViolet.copy(alpha = 0f)
        ) else listOf(
            RiftCyan.copy(alpha = 0f),
            RiftCyanHi.copy(alpha = 0.92f),
            RiftCyan.copy(alpha = 0f)
        ),
        startX = margin,
        endX = W - margin
    )
    val glowBrush = Brush.horizontalGradient(
        colors = if (wThink > 0.4f) listOf(
            RiftViolet.copy(alpha = 0f),
            RiftGold.copy(alpha = 0.22f),
            RiftViolet.copy(alpha = 0f)
        ) else listOf(
            RiftCyan.copy(alpha = 0f),
            RiftCyanHi.copy(alpha = 0.22f),
            RiftCyan.copy(alpha = 0f)
        ),
        startX = margin,
        endX = W - margin
    )
    val lw = (1.5f + wListen * 0.8f + wSpeak * 0.9f).dp.toPx()

    // glow pass (soft halo) then core pass
    drawPath(linePath, glowBrush, style = Stroke(width = lw + 8f, cap = StrokeCap.Round))
    linePathLower?.let { drawPath(it, glowBrush, style = Stroke(width = lw + 8f, cap = StrokeCap.Round)) }
    drawPath(linePath, coreBrush, style = Stroke(width = lw, cap = StrokeCap.Round))
    linePathLower?.let { drawPath(it, coreBrush, style = Stroke(width = lw, cap = StrokeCap.Round)) }
}