package com.aetheria.aura.avatar

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.BuildConfig

/** One line in the chat transcript. */
data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    /** True for the small backend/timing line under a reply. */
    val isStats: Boolean = false
)

private val GlassBg = Color(0x0AFFFFFF)
private val GlassBorder = Color(0x4738BDF8)

private enum class DockIcon { PHONE, MESSAGE, GLOBE, CAMERA }

/**
 * Dock icons drawn from primitives only (no path parsing): the PathParser ->
 * asComposePath -> drawPath chain silently renders nothing on this device,
 * while direct draw primitives work (see CommandIcon below).
 */
private fun DrawScope.drawDockIcon(icon: DockIcon, col: Color) {
    val sw = 1.6f
    when (icon) {
        DockIcon.PHONE -> {
            // stylized handset: a diagonal pill
            rotate(45f) {
                drawRoundRect(
                    color = col,
                    topLeft = Offset(7.5f, 8.5f),
                    size = Size(9f, 7f),
                    cornerRadius = CornerRadius(3.5f, 3.5f),
                    style = Stroke(width = sw)
                )
            }
        }
        DockIcon.MESSAGE -> {
            // speech bubble + tail
            drawRoundRect(
                color = col,
                topLeft = Offset(3f, 5f),
                size = Size(18f, 12f),
                cornerRadius = CornerRadius(3.5f, 3.5f),
                style = Stroke(width = sw)
            )
            drawLine(col, Offset(9f, 16.8f), Offset(6f, 21f), sw, StrokeCap.Round)
            drawLine(col, Offset(12f, 16.8f), Offset(10f, 21f), sw, StrokeCap.Round)
        }
        DockIcon.GLOBE -> {
            drawCircle(col, radius = 9f, center = Offset(12f, 12f), style = Stroke(width = sw))
            drawLine(col, Offset(3f, 12f), Offset(21f, 12f), sw, StrokeCap.Round)
            drawOval(
                color = col,
                topLeft = Offset(12f, 3.5f),
                size = Size(0.01f, 17f),
                style = Stroke(width = sw)
            )
        }
        DockIcon.CAMERA -> {
            drawRoundRect(
                color = col,
                topLeft = Offset(3f, 7f),
                size = Size(18f, 12f),
                cornerRadius = CornerRadius(2.5f, 2.5f),
                style = Stroke(width = sw)
            )
            drawLine(col, Offset(9f, 7f), Offset(9f, 4.5f), sw, StrokeCap.Round)
            drawLine(col, Offset(9f, 4.5f), Offset(15f, 4.5f), sw, StrokeCap.Round)
            drawLine(col, Offset(15f, 4.5f), Offset(15f, 7f), sw, StrokeCap.Round)
            drawCircle(col, radius = 4f, center = Offset(12f, 13f), style = Stroke(width = sw))
        }
    }
}

private fun stateLabel(mood: AuraMood): String = when (mood) {
    AuraMood.LISTENING -> "listening…"
    AuraMood.THINKING -> "thinking…"
    AuraMood.SPEAKING -> "speaking…"
    AuraMood.SEEING -> "seeing…"
    AuraMood.SLEEPING -> "sleeping…"
    AuraMood.ACTING -> "acting…"
    AuraMood.ERROR -> "something went wrong"
    AuraMood.IDLE -> ""
}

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
    onGearClicked: () -> Unit = {},
    messages: List<ChatMessage> = emptyList(),
    screenContext: com.aetheria.aura.ui.ScreenContext? = null,
    onScreenContextClick: () -> Unit = {},
    onStop: () -> Unit = {},
) {
    val context = LocalContext.current
    var drawerOpen by remember { mutableStateOf(false) }
    var briefExpanded by remember { mutableStateOf(false) }

    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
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
        // Top bar: build tag + settings gear
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                BuildConfig.VERSION_NAME,
                color = Color.White.copy(alpha = 0.3f),
                fontSize = 11.sp
            )
            Spacer(Modifier.weight(1f))
            // Stage 2: stop button — cancels generation immediately.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.08f))
                    .clickable { onStop() },
                contentAlignment = Alignment.Center
            ) {
                Text("stop", color = AuraColors.Amber.copy(alpha = 0.9f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            // Stage 2: action history — last executed commands to the clipboard.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.06f))
                    .clickable {
                        val f = java.io.File(context.filesDir, "action_log.txt")
                        val text = if (f.exists()) f.readLines().takeLast(10)
                            .joinToString("\n") else "no actions yet"
                        val cm = context.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE
                        ) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("aura_action_log", text))
                        android.widget.Toast.makeText(
                            context, "Action history copied", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("hist", color = AuraColors.Cyan.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            // Stage 1: copy the last crash/error text to the clipboard.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.06f))
                    .clickable {
                        val engine = com.aetheria.aura.geniex.GenieXInferenceEngine
                            .getInstance(context)
                        val text = engine.lastError ?: "no error recorded"
                        val cm = context.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE
                        ) as android.content.ClipboardManager
                        cm.setPrimaryClip(
                            android.content.ClipData.newPlainText("aura_last_error", text)
                        )
                        android.widget.Toast.makeText(
                            context, "Last error copied", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("log", color = AuraColors.Cyan.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.1f))
                    .clickable { onGearClicked() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", color = AuraColors.Cyan, fontSize = 22.sp)
            }
        }

        // Sidebar (from the "i like this one" mockup): right-edge vertical panel —
        // hand (accessibility), scroll, camera, terminal (Termux), mic, gear.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val tileMod = Modifier
                    .padding(vertical = 4.dp)
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                // hand -> accessibility settings
                Box(tileMod.clickable {
                    launch(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(22.dp)) {
                        val c = AuraColors.Cyan
                        val w = size.width
                        drawCircle(c, radius = w * 0.18f, center = Offset(w * 0.35f, size.height * 0.30f))
                        drawLine(c, Offset(w * 0.35f, size.height * 0.48f),
                            Offset(w * 0.35f, size.height * 0.90f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.35f, size.height * 0.62f),
                            Offset(w * 0.78f, size.height * 0.80f), 2.4f, StrokeCap.Round)
                    }
                }
                // scroll -> swipe down on the current screen (accessibility)
                Box(tileMod.clickable {
                    com.aetheria.aura.accessibility.AuraAccessibilityService.instance?.swipe("down")
                }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(22.dp)) {
                        val c = AuraColors.Cyan
                        val w = size.width
                        val h = size.height
                        drawLine(c, Offset(w * 0.30f, h * 0.15f), Offset(w * 0.30f, h * 0.55f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.30f, h * 0.15f), Offset(w * 0.12f, h * 0.35f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.30f, h * 0.15f), Offset(w * 0.48f, h * 0.35f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.70f, h * 0.85f), Offset(w * 0.70f, h * 0.45f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.70f, h * 0.85f), Offset(w * 0.52f, h * 0.65f), 2.4f, StrokeCap.Round)
                        drawLine(c, Offset(w * 0.70f, h * 0.85f), Offset(w * 0.88f, h * 0.65f), 2.4f, StrokeCap.Round)
                    }
                }
                // camera -> camera app
                Box(tileMod.clickable {
                    launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(22.dp)) {
                        drawDockIcon(DockIcon.CAMERA, AuraColors.Cyan)
                    }
                }
                // terminal -> open Termux
                Box(tileMod.clickable {
                    launch(context.packageManager.getLaunchIntentForPackage("com.termux")
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.termux")))
                }, contentAlignment = Alignment.Center) {
                    Text(">_", color = AuraColors.Cyan, fontSize = 15.sp)
                }
                // mic -> voice input
                Box(tileMod.clickable { onMic() }, contentAlignment = Alignment.Center) {
                    CommandIcon(sendMode = false)
                }
                // gear -> settings hub
                Box(tileMod.clickable { onGearClicked() }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(22.dp)) {
                        val c = AuraColors.Cyan
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        drawCircle(c, radius = size.width * 0.20f, center = Offset(cx, cy),
                            style = Stroke(width = 2.2f))
                        for (i in 0 until 8) {
                            val a = Math.toRadians(i * 45.0)
                            drawLine(
                                c,
                                Offset((cx + kotlin.math.cos(a) * size.width * 0.30f).toFloat(),
                                    (cy + kotlin.math.sin(a) * size.width * 0.30f).toFloat()),
                                Offset((cx + kotlin.math.cos(a) * size.width * 0.44f).toFloat(),
                                    (cy + kotlin.math.sin(a) * size.width * 0.44f).toFloat()),
                                2.2f, StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }

        // Chat20 B: context chip — the app you're actually in, from real
        // accessibility window events. Tap reads its visible text into chat.
        if (screenContext != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                    .clickable { onScreenContextClick() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(AuraColors.Mint)
                )
                Spacer(Modifier.size(9.dp))
                Text(
                    "You're in: ${screenContext.appLabel}",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                Text(
                    "what's here?",
                    color = AuraColors.Cyan.copy(alpha = 0.7f),
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Brief slot: idle-only, expandable; hidden once the conversation starts
        if (mood == AuraMood.IDLE && messages.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .clickable { briefExpanded = !briefExpanded }
                    .padding(horizontal = 18.dp, vertical = 13.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AuraColors.Cyan)
                    )
                    Spacer(Modifier.size(9.dp))
                    Text(
                        "Aura Brief — 3 things today",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        Modifier
                            .size(width = 18.dp, height = 2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x59FFFFFF))
                    )
                }
                AnimatedVisibility(visible = briefExpanded) {
                    Column(Modifier.padding(top = 9.dp)) {
                        listOf(
                            "16:00 — Hermes build pipeline check",
                            "18:30 — Dinner reservation confirmed",
                            "Shizuku bridge & Termux daemon healthy"
                        ).forEach { item ->
                            Row(
                                Modifier.padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("●", color = AuraColors.Cyan, fontSize = 8.sp)
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    item,
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Light
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Center: the Horizon Rift, and the transcript when there is one
        Box(
            Modifier
                .fillMaxWidth()
                .weight(if (messages.isEmpty()) 1f else 0.55f)
        ) {
            RiftCanvas(mood, modifier = Modifier.fillMaxSize())
            if (messages.isNotEmpty()) {
                val list = rememberLazyListState()
                LaunchedEffect(messages.size) { list.animateScrollToItem(messages.size - 1) }
                LazyColumn(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.52f)
                        .padding(bottom = 96.dp),
                    state = list
                ) {
                    items(messages) { m ->
                        if (m.isStats) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                SelectionContainer {
                                    Text(
                                        m.text,
                                        color = Color.White.copy(alpha = 0.55f),
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        } else {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                SelectionContainer {
                                    Text(
                                        m.text,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(
                                                if (m.fromUser) Color(0xFF123A44) else Color(0xFF14181F)
                                            )
                                            .padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // State label under the rift
        val label = stateLabel(mood)
        Box(Modifier.height(18.dp)) {
            if (label.isNotEmpty()) {
                Text(
                    label,
                    fontSize = 11.5.sp,
                    letterSpacing = 0.06.sp,
                    color = when (mood) {
                        AuraMood.THINKING -> Color(0xAA9DC5FF)
                        AuraMood.SEEING -> Color(0xD600F5D4)
                        AuraMood.SLEEPING -> Color(0xAAF59E0B)
                        else -> Color(0xBD38BDF8)
                    }
                )
            }
        }

        if (status != null) {
            Text(status, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }

        // Whisper ask bar
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0x0712181F))
                .border(1.dp, Color(0x1438BDBF), RoundedCornerShape(24.dp))
                .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(AuraColors.Cyan),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                decorationBox = { inner ->
                    Box(Modifier.padding(vertical = 10.dp)) {
                        if (input.isEmpty()) {
                            Text(
                                "Ask Aura…",
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 15.sp
                            )
                        }
                        inner()
                    }
                }
            )
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AuraColors.Cyan.copy(alpha = 0.18f))
                    .clickable { if (input.isBlank()) onMic() else onSubmit() },
                contentAlignment = Alignment.Center
            ) {
                CommandIcon(sendMode = input.isNotBlank())
            }
        }

        // 84dp glass dock: phone / messages / internet / camera.
        // ONE canvas draws all four icons (child-Canvases in this Tree render
        // intermittently; the single-canvas overlay is the proven-working path).
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(28.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val slot = Modifier.weight(1f).fillMaxHeight()
                Box(slot.clickable { launch(Intent(Intent.ACTION_DIAL)) })
                Box(
                    slot.clickable {
                        launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
                    }
                )
                Box(slot.clickable {
                    // Target the default browser explicitly so there is no chooser
                    // and no silent failure; fall back to any browser if it is gone.
                    val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).apply {
                        setPackage("com.android.chrome")
                    }
                    if (view.resolveActivity(context.packageManager) == null) {
                        view.setPackage(null)
                    }
                    launch(view)
                })
                Box(
                    slot.clickable {
                        launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                    }
                )
            }
            // The single icon canvas, overlaid and pointer-transparent
            Canvas(Modifier.matchParentSize()) {
                val iconPx = 27.dp.toPx()
                val s = iconPx / 24f
                val cy = size.height / 2f
                val cell = size.width / 4f
                DockIcon.entries.forEachIndexed { i, icon ->
                                val cx = cell * (i + 0.5f)
                                // scale() with no pivot scales around the region CENTER, not the
                                // origin — that put every icon off-position (invisible dock).
                                // Pivot at Zero and center each 24-unit glyph on its cell.
                                translate(cx - 12f * s, cy - 12f * s) {
                                    scale(s, pivot = Offset.Zero) {
                                        drawDockIcon(icon, Color(0xFFE2E8F0).copy(alpha = 0.92f))
                                    }
                                }
                            }
            }
            // single soft underglow bar beneath the dock
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 6.dp)
                    .size(width = 200.dp, height = 10.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(999.dp))
                        .background(AuraColors.Cyan.copy(alpha = 0.4f))
                )
            }
        }

        // Swipe-up handle: DRAG to open the drawer (a stray tap can't open it
        // over the ask bar anymore — that was the 'clicking the bar opens apps' bug)
        Box(
            Modifier
                .padding(top = 15.dp)
                .size(width = 120.dp, height = 16.dp)
                .pointerInput(Unit) {
                    detectDragGestures(onDragEnd = { drawerOpen = true }) { _, _ -> }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(width = 120.dp, height = 2.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x40FFFFFF))
            )
        }
        Spacer(Modifier.height(6.dp))
    }

    // Slide-up app drawer with the real launchable apps
    AnimatedVisibility(
        visible = drawerOpen,
        enter = slideInVertically { it },
        exit = slideOutVertically { it }
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3000000))
                    .clickable { drawerOpen = false }
            )
            val entries = remember {
                val pm = context.packageManager
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
                ).map {
                    it.loadLabel(pm).toString() to it.activityInfo.packageName
                }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.72f)
                    // stops above the dock+handle: ask bar and dock stay usable while open
                    .padding(bottom = 124.dp)
                    .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .background(Color(0xF00A0E16))
                    .border(1.dp, GlassBorder, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 8.dp)
                        .size(width = 44.dp, height = 3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0x47FFFFFF))
                        .clickable { drawerOpen = false }
                )
                Text(
                    "Apps",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(64.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(entries) { entry ->
                        val (label, pkg) = entry
                        Column(
                            Modifier.clickable {
                                val i = context.packageManager.getLaunchIntentForPackage(pkg)
                                if (i != null) {
                                    launch(i)
                                    drawerOpen = false
                                }
                            },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(GlassBg)
                                    .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(17.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label.firstOrNull()?.uppercase() ?: "?",
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Light
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(
                                label,
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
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