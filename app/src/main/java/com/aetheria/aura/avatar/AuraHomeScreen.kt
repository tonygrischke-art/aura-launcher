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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.BuildConfig
import com.aetheria.aura.chat.ChatHistoryStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    // Size-relative units: the glyph fills the tile at ANY canvas size
    // (absolute-unit coordinates rendered tiny at 22dp sidebar tiles).
    val u = size.width / 24f
    val sw = 1.6f * u
    when (icon) {
        DockIcon.PHONE -> {
            // Classic handset: a thick arc (the body) with two earpiece blocks.
            // The old diagonal pill read as a small hollow ring at dock size.
            val bodyW = 2.2f * u
            drawArc(
                color = col,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(4f * u, 5f * u),
                size = Size(16f * u, 15f * u),
                style = Stroke(width = bodyW, cap = StrokeCap.Round)
            )
            // earpiece ends
            drawRoundRect(
                color = col,
                topLeft = Offset(3f * u, 13f * u),
                size = Size(4f * u, 6f * u),
                cornerRadius = CornerRadius(1.4f * u, 1.4f * u),
                style = Stroke(width = sw)
            )
            drawRoundRect(
                color = col,
                topLeft = Offset(17f * u, 13f * u),
                size = Size(4f * u, 6f * u),
                cornerRadius = CornerRadius(1.4f * u, 1.4f * u),
                style = Stroke(width = sw)
            )
        }
        DockIcon.MESSAGE -> {
            // speech bubble + tail
            drawRoundRect(
                color = col,
                topLeft = Offset(3f * u, 5f * u),
                size = Size(18f * u, 12f * u),
                cornerRadius = CornerRadius(3.5f * u, 3.5f * u),
                style = Stroke(width = sw)
            )
            drawLine(col, Offset(9f * u, 16.8f * u), Offset(6f * u, 21f * u), sw, StrokeCap.Round)
            drawLine(col, Offset(12f * u, 16.8f * u), Offset(10f * u, 21f * u), sw, StrokeCap.Round)
        }
        DockIcon.GLOBE -> {
            drawCircle(col, radius = 9f * u, center = Offset(12f * u, 12f * u), style = Stroke(width = sw))
            drawLine(col, Offset(3f * u, 12f * u), Offset(21f * u, 12f * u), sw, StrokeCap.Round)
            drawOval(
                color = col,
                topLeft = Offset(12f * u, 3.5f * u),
                size = Size(0.01f * u, 17f * u),
                style = Stroke(width = sw)
            )
        }
        DockIcon.CAMERA -> {
            drawRoundRect(
                color = col,
                topLeft = Offset(3f * u, 7f * u),
                size = Size(18f * u, 12f * u),
                cornerRadius = CornerRadius(2.5f * u, 2.5f * u),
                style = Stroke(width = sw)
            )
            drawLine(col, Offset(9f * u, 7f * u), Offset(9f * u, 4.5f * u), sw, StrokeCap.Round)
            drawLine(col, Offset(9f * u, 4.5f * u), Offset(15f * u, 4.5f * u), sw, StrokeCap.Round)
            drawLine(col, Offset(15f * u, 4.5f * u), Offset(15f * u, 7f * u), sw, StrokeCap.Round)
            drawCircle(col, radius = 4f * u, center = Offset(12f * u, 13f * u), style = Stroke(width = sw))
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
    /** True while the soft keyboard is open (hides the dock). */
    keyboardOpen: Boolean = false,
    /** Conversation title for the chat header ("" = a fresh chat). */
    chatTitle: String = "",
    /** Chat33: minimized = the transcript is hidden behind a one-line strip. */
    chatMinimized: Boolean = false,
    onToggleMinimize: () -> Unit = {},
    /** Back to the recent-chats list. */
    onOpenChats: () -> Unit = {},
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

    // The sidebar is an OVERLAY on the right edge, not flow content: as a
    // flow row it consumed ~1750px of column height and clipped the
    // transcript to a bottom strip (the Chat27 "chat is a small strip" bug).
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
    ) {
    Column(
        Modifier.fillMaxSize(),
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

        // Chat33 header: conversation title, back to chats, minimize toggle.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                chatTitle.ifBlank { "New chat" },
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.06f))
                    .clickable { onOpenChats() },
                contentAlignment = Alignment.Center
            ) {
                Text("chats", color = AuraColors.Cyan.copy(alpha = 0.6f), fontSize = 11.sp)
            }
            Spacer(Modifier.size(6.dp))
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AuraColors.Cyan.copy(alpha = 0.06f))
                    .clickable { onToggleMinimize() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (chatMinimized) "▴" else "▾",
                    color = AuraColors.Cyan.copy(alpha = 0.8f),
                    fontSize = 15.sp
                )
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
                // Chat27: the transcript fills the whole center column once
                // it starts - no 55% cap, no clipping to a strip.
                .weight(1f)
        ) {
            RiftCanvas(mood, modifier = Modifier.fillMaxSize())
            if (messages.isNotEmpty()) {
                if (chatMinimized) {
                    // Minimized (Chat33): the transcript hides behind one line
                    // of the latest exchange — nothing for onlookers to read.
                    // Tap the strip to expand back.
                    val last = messages.lastOrNull { !it.isStats && it.text.isNotBlank() }
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = 4.dp, end = 56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xF014181F))
                            .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                            .clickable { onToggleMinimize() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (chatMinimized) "▴" else "▾",
                            color = AuraColors.Cyan,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            (if (last?.fromUser == true) "You: " else "Aura: ") +
                                (last?.text ?: ""),
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                val list = rememberLazyListState()
                // Follow the stream: re-scroll on EVERY message-list change
                // (new bubble AND token appends), not just on a new message —
                // otherwise a growing reply is clipped below the viewport.
                LaunchedEffect(messages) { list.animateScrollToItem(messages.size - 1) }
                LazyColumn(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight()
                        // clear the right-edge dock overlay; the black backdrop
                        // keeps the waveform line from cutting through the chat
                        .padding(bottom = 4.dp, end = 56.dp)
                        .background(Color.Black),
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

        // (The bottom dock was removed by user choice — the right-edge sidebar
        // is the only dock now: more screen real estate, cleaner.)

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

        // Keyboard open (Chat33/UX): hide the dock so it can never overlap
        // the mic button or the input field. [keyboardOpen] comes from the
        // activity's window layout check (a real IME height, not insets
        // machinery that this Compose version does not resolve cleanly).

        // Sidebar - the ONLY dock now (user preference over the bottom bar).
        // Chat27: every tile carries a text label, all glyphs are 22dp
        // centered in a 44dp box like the mic; the duplicate gear tile is
        // gone (the top app bar gear is the single settings entry).
        // OVERLAY (TopEnd): floats over the right edge below the top bar
        // so it no longer consumes column height.
        if (!keyboardOpen) {
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // phone -> dialer
            SidebarTile("Phone", onClick = { launch(Intent(Intent.ACTION_DIAL)) }) {
                Canvas(Modifier.size(22.dp)) { drawDockIcon(DockIcon.PHONE, AuraColors.Cyan) }
            }
            // messages -> SMS
            SidebarTile("Text", onClick = {
                launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
            }) {
                Canvas(Modifier.size(22.dp)) { drawDockIcon(DockIcon.MESSAGE, AuraColors.Cyan) }
            }
            // browser -> Chrome (or any browser)
            SidebarTile("Web", onClick = {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).apply {
                    setPackage("com.android.chrome")
                }
                if (view.resolveActivity(context.packageManager) == null) {
                    view.setPackage(null)
                }
                launch(view)
            }) {
                Canvas(Modifier.size(22.dp)) { drawDockIcon(DockIcon.GLOBE, AuraColors.Cyan) }
            }
            // camera -> camera app
            SidebarTile("Camera", onClick = {
                launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            }) {
                Canvas(Modifier.size(22.dp)) { drawDockIcon(DockIcon.CAMERA, AuraColors.Cyan) }
            }
            // terminal -> open Termux
            SidebarTile("Termux", onClick = {
                launch(context.packageManager.getLaunchIntentForPackage("com.termux")
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.termux")))
            }) {
                Text(">_", color = AuraColors.Cyan, fontSize = 15.sp)
            }
            // mic -> voice input
            SidebarTile("Voice", onClick = { onMic() }) {
                CommandIcon(sendMode = false)
            }
        }
        }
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

/**
 * One labeled sidebar tile (Chat27): a 44dp glass box with a centered
 * 22dp glyph (same footprint as the mic) plus a small text label under it.
 */
@Composable
private fun SidebarTile(label: String, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(vertical = 3.dp)
            .width(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GlassBg)
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { glyph() }
        Text(
            label,
            color = AuraColors.Cyan.copy(alpha = 0.85f),
            fontSize = 9.sp,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 5.dp)
        )
    }
}

/**
 * Chat33: the recent-chats list — the shell's entry point. The home screen
 * opens here, so the app never re-opens mid-conversation over your shoulder.
 */
@Composable
fun ChatsScreen(
    conversations: List<ChatHistoryStore.Conversation>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "Chats",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 22.sp,
                modifier = Modifier.padding(vertical = 12.dp)
            )
            // + New chat
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                    .clickable { onNew() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("+", color = AuraColors.Cyan, fontSize = 18.sp)
                Spacer(Modifier.size(10.dp))
                Text(
                    "New chat",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 15.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            if (conversations.isEmpty()) {
                Text(
                    "No recent chats yet.",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 13.sp
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(conversations) { c ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(GlassBg)
                            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                            .clickable { onOpen(c.id) }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.title.ifBlank { "New chat" },
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                SimpleDateFormat("MMM d, h:mm a", Locale.US)
                                    .format(Date(c.updatedAt)),
                                color = Color.White.copy(alpha = 0.45f),
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable { onDelete(c.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "✕",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 13.sp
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