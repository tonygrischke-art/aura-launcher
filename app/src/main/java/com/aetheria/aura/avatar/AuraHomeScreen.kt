package com.aetheria.aura.avatar

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AuraStatusAction(val label: String, val onClick: () -> Unit)

@Composable
fun AuraHomeScreen(
    mood: AuraMood,
    input: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onMic: () -> Unit,
    status: String?,
    modifier: Modifier = Modifier,
    statusActions: List<AuraStatusAction> = emptyList(),
) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
    val clock = remember(now) { SimpleDateFormat("h:mm", Locale.getDefault()).format(now) }
    val date = remember(now) { SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now) }

    // Orb animation state
    val breathPhase = rememberNeutralAnimation()
    val ripplePhase = rememberListeningAnimation()
    val rotationDegrees = rememberThinkingAnimation()
    val violetShift = rememberThinkingVioletShift()
    val speakingMouthOpen = rememberSpeakingAnimation(targetMouthOpen = if (mood == AuraMood.SPEAKING) 1f else 0f)
    val actingPulsePhase = rememberActingAnimation()
    val (errorFlashPhase, errorDimPhase) = rememberErrorAnimation()

    // Map AuraMood to AvatarState
    val avatarState = when (mood) {
        AuraMood.IDLE -> AvatarState.Neutral(breathPhase = breathPhase)
        AuraMood.LISTENING -> AvatarState.Listening(ripplePhase = ripplePhase, scale = 1.1f)
        AuraMood.THINKING -> AvatarState.Thinking(rotationDegrees = rotationDegrees, violetShift = violetShift)
        AuraMood.SPEAKING -> AvatarState.Speaking(mouthOpen = speakingMouthOpen, scale = 1f)
        AuraMood.ACTING -> AvatarState.Acting(pulsePhase = actingPulsePhase, scale = 1.05f)
        AuraMood.ERROR -> AvatarState.Error(flashPhase = errorFlashPhase, dimPhase = errorDimPhase)
    }

    Column(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))
        Text(clock, color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Thin)
        Text(date, color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)

        // Orb - fills available space
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            OrbRenderer(
                state = avatarState,
                mouthOpen = speakingMouthOpen,
                Modifier.size(side)
            )
        }

        if (status != null) {
            Text(status, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        }
        if (statusActions.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                statusActions.forEach { action ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AuraColors.Cyan.copy(alpha = 0.14f))
                            .border(1.dp, AuraColors.Cyan.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .clickable { action.onClick() }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(action.label, color = AuraColors.Cyan, fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF14181F))
                .border(1.dp, AuraColors.Cyan.copy(alpha = 0.25f), RoundedCornerShape(28.dp))
                .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.weight(1f).onFocusChanged { onFocusChange(it.isFocused) },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                cursorBrush = SolidColor(AuraColors.Cyan),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                decorationBox = { inner ->
                    Box(Modifier.padding(vertical = 10.dp)) {
                        if (input.isEmpty()) {
                            Text("Ask Aura...", color = Color.White.copy(alpha = 0.4f), fontSize = 16.sp)
                        }
                        inner()
                    }
                }
            )
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(AuraColors.Cyan.copy(alpha = 0.18f))
                    .clickable { if (input.isBlank()) onMic() else onSubmit() },
                contentAlignment = Alignment.Center
            ) {
                CommandIcon(sendMode = input.isNotBlank())
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun CommandIcon(sendMode: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val col = AuraColors.Cyan
        val sw = 2.dp.toPx()
        if (sendMode) {
            drawLine(col, Offset(w * 0.5f, h * 0.85f), Offset(w * 0.5f, h * 0.15f), sw, StrokeCap.Round)
            drawLine(col, Offset(w * 0.5f, h * 0.15f), Offset(w * 0.22f, h * 0.43f), sw, StrokeCap.Round)
            drawLine(col, Offset(w * 0.5f, h * 0.15f), Offset(w * 0.78f, h * 0.43f), sw, StrokeCap.Round)
        } else {
            drawRoundRect(col, topLeft = Offset(w * 0.36f, h * 0.05f), size = Size(w * 0.28f, h * 0.5f),
                cornerRadius = CornerRadius(w * 0.14f, w * 0.14f))
            drawArc(col, 0f, 180f, false, topLeft = Offset(w * 0.2f, h * 0.25f), size = Size(w * 0.6f, h * 0.5f),
                style = Stroke(sw, cap = StrokeCap.Round))
            drawLine(col, Offset(w * 0.5f, h * 0.75f), Offset(w * 0.5f, h * 0.95f), sw, StrokeCap.Round)
        }
    }
}

// Violet shift animation for thinking state
@Composable
fun rememberThinkingVioletShift(): Float {
    val infiniteTransition = rememberInfiniteTransition(label = "violetShift")
    return infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = Easing { it }),
            repeatMode = RepeatMode.Reverse
        ),
        label = "violetShift"
    ).value
}