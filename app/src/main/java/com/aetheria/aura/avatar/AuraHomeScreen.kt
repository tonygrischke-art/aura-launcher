package com.aetheria.aura.avatar

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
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
import com.aetheria.aura.ui.OrbTheme
import com.aetheria.aura.ui.OrbTheme.orbGlow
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
    /** Chat35: non-null when accessibility is off and a command needed it.
     *  Renders a tappable "Enable accessibility" chip above the status line. */
    onEnableAccessibility: (() -> Unit)? = null,
    /** Chat34: the rail's "New Chat" action - a fresh chat on this screen. */
    onNewChat: () -> Unit = {},
) {
    val context = LocalContext.current
    var drawerOpen by remember { mutableStateOf(false) }
    var briefExpanded by remember { mutableStateOf(false) }

    // Chat34: the rail is data. Slots persist to filesDir/sidebar.json.
    var slots by remember { mutableStateOf(SidebarStore.load(context)) }
    var editingIndex by remember { mutableStateOf<Int?>(null) } // null = closed
    var slotSearch by remember { mutableStateOf("") }

    fun persistSlots(next: List<SidebarSlot>) {
        slots = next
        SidebarStore.save(context, next)
    }

    /** Implicit intents for the four default (package-less) slots. */
    val defaultIntents = remember {
        mapOf(
            "phone" to Intent(Intent.ACTION_DIAL),
            "text" to Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            "web" to Intent(Intent.ACTION_VIEW, Uri.parse("https://")).apply {
                setPackage("com.android.chrome")
            },
            "camera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
    }

    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /** Run a rail slot: actions route in-app; apps launch by package, with
     *  a toast when a previously assigned app was uninstalled. */
    fun runSlot(slot: SidebarSlot) {
        when {
            slot.kind == SidebarSlot.KIND_ACTION -> when (slot.actionId) {
                SidebarSlot.ACTION_NEW_CHAT -> onNewChat()
                SidebarSlot.ACTION_CHATS -> onOpenChats()
                SidebarSlot.ACTION_VOICE -> onMic()
                SidebarSlot.ACTION_TERMUX -> launch(
                    context.packageManager.getLaunchIntentForPackage("com.termux")
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.termux"))
                )
            }
            slot.packageName != null -> {
                val intent = context.packageManager.getLaunchIntentForPackage(slot.packageName)
                if (intent != null) {
                    launch(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    android.widget.Toast.makeText(
                        context,
                        "\"${slot.label}\" isn't installed anymore. Long-press the tile to pick another app.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            else -> slot.launchIntentFor(defaultIntents)?.let { launch(it) }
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
                    .background(OrbTheme.Cyan.copy(alpha = 0.08f))
                    .clickable { onStop() },
                contentAlignment = Alignment.Center
            ) {
                Text("stop", color = OrbTheme.Amber.copy(alpha = 0.9f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            // Stage 2: action history — last executed commands to the clipboard.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OrbTheme.Cyan.copy(alpha = 0.06f))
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
                Text("hist", color = OrbTheme.Cyan.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            // Stage 1: copy the last crash/error text to the clipboard.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OrbTheme.Cyan.copy(alpha = 0.06f))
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
                Text("log", color = OrbTheme.Cyan.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Spacer(Modifier.size(6.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OrbTheme.Cyan.copy(alpha = 0.1f))
                    .clickable { onGearClicked() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", color = OrbTheme.Cyan, fontSize = 22.sp)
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
                    .background(OrbTheme.Cyan.copy(alpha = 0.06f))
                    .clickable { onOpenChats() },
                contentAlignment = Alignment.Center
            ) {
                Text("chats", color = OrbTheme.Cyan.copy(alpha = 0.6f), fontSize = 11.sp)
            }
            Spacer(Modifier.size(6.dp))
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OrbTheme.Cyan.copy(alpha = 0.06f))
                    .clickable { onToggleMinimize() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (chatMinimized) "▴" else "▾",
                    color = OrbTheme.Cyan.copy(alpha = 0.8f),
                    fontSize = 15.sp
                )
            }
        }

        // Chat20 B: context chip — the app you're actually in, from real
        // accessibility window events. Tap reads its visible text into chat.
        // Chat35: background stops short of the right rail (its own gutter).
        if (screenContext != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OrbTheme.GlassFillSofter)
                    .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(12.dp))
                    .clickable { onScreenContextClick() }
                    .padding(start = 14.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(OrbTheme.Mint)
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
                    color = OrbTheme.Cyan.copy(alpha = 0.7f),
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Brief slot: idle-only, expandable; hidden once the conversation starts
        // Chat35: background stops short of the right rail (its own gutter).
        if (mood == AuraMood.IDLE && messages.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(OrbTheme.GlassFillSofter)
                    .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(16.dp))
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
                            .background(OrbTheme.Cyan)
                    )
                    Spacer(Modifier.size(9.dp))
                    Text(
                        "Eve Brief — 3 things today",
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
                                Text("●", color = OrbTheme.Cyan, fontSize = 8.sp)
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
                            .background(OrbTheme.GlassPanelStrong)
                            .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(16.dp))
                            .clickable { onToggleMinimize() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (chatMinimized) "▴" else "▾",
                            color = OrbTheme.Cyan,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            (if (last?.fromUser == true) "You: " else "Eve: ") +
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
                                                if (m.fromUser) OrbTheme.GlassBubbleUser else OrbTheme.GlassBubbleEve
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
                        AuraMood.THINKING -> Color(0xAA5AD0FF)
                        AuraMood.SEEING -> Color(0xD698FFCE)
                        AuraMood.SLEEPING -> Color(0xAAF59E0B)
                        else -> Color(0xBD7CE8FF)
                    }
                )
            }
        }

        if (status != null) {
            Text(status, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp,
                modifier = Modifier.padding(end = 54.dp))
            Spacer(Modifier.height(8.dp))
        }

        // Chat35: accessibility prompt — shown when a command needed the
        // accessibility service and couldn't run. One tap opens the settings page.
        if (onEnableAccessibility != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x26F59E0B))
                    .border(1.dp, Color(0x66F59E0B), RoundedCornerShape(12.dp))
                    .clickable { onEnableAccessibility() }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF59E0B))
                )
                Spacer(Modifier.size(9.dp))
                Text(
                    "Accessibility is off — tap to enable it",
                    color = Color(0xFFFFD54F),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Text("→", color = Color(0xFFF59E0B), fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
        }

        // Whisper ask bar
        Row(
            Modifier
                .fillMaxWidth()
                .orbGlow(RoundedCornerShape(24.dp), 22.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(OrbTheme.GlassPanelSoft)
                .border(1.dp, OrbTheme.BorderAccentSoft, RoundedCornerShape(24.dp))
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
                cursorBrush = SolidColor(OrbTheme.Cyan),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                decorationBox = { inner ->
                    Box(Modifier.padding(vertical = 10.dp)) {
                        if (input.isEmpty()) {
                            Text(
                                "Ask Eve…",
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
                    .background(OrbTheme.Cyan.copy(alpha = 0.18f))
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
                    .background(
                        // Flat home line, tinted with the orb's cyan→magenta
                        // sweep gradient (exact sweep hexes from OrbView).
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF00E5FF),
                                Color(0xFF5AD0FF),
                                Color(0xFFB388FF),
                                Color(0xFFFF4DC4)
                            )
                        )
                    )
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
                // Chat34: start BELOW the chat header row (title + chats +
                // minimize) so the rail can never overlap those controls, and
                // never reach the bottom ask bar (<= 6 tiles * ~74dp).
                .padding(top = 96.dp, bottom = 4.dp)
                .width(46.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            slots.forEachIndexed { index, slot ->
                RailSlot(
                    slot = slot,
                    onTap = { runSlot(slot) },
                    onLongPress = { editingIndex = index }
                )
            }
            // The always-present customize trigger: long-press a slot to
            // reassign it, or tap this to fill an empty slot.
            SidebarTile(
                "Edit",
                modifier = Modifier
                    .onGloballyPositioned { coords ->
                        // Report the Edit trigger's window y-range so the
                        // floating orb can clamp itself clear of it (Chat102).
                        val top = coords.positionInWindow().y
                        com.aetheria.aura.AuraPrefs.setRailEditZone(
                            top, top + coords.size.height
                        )
                    }
                    .clickable { editingIndex = slots.size }
            ) {
                Text("+", color = OrbTheme.Cyan, fontSize = 18.sp)
            }
        }
        }
    }

    // Slide-up app drawer with the real launchable apps (Chat34 rebuild).
    AnimatedVisibility(
        visible = drawerOpen,
        enter = slideInVertically { it },
        exit = slideOutVertically { it }
    ) {
        // Chat34: recents/pinned/hidden are state so the drawer reflects edits.
        var pinnedPkgs by remember { mutableStateOf(DrawerStore.pinned(context)) }
        var hiddenPkgs by remember { mutableStateOf(DrawerStore.hidden(context)) }
        var recentsPkgs by remember { mutableStateOf(DrawerStore.recents(context)) }
        var drawerSearch by remember { mutableStateOf("") }
        var menuApp by remember { mutableStateOf<Triple<String, String, String>?>(null) }
        var slotChooserFor by remember { mutableStateOf<Triple<String, String, String>?>(null) }
        var showMissing by remember { mutableStateOf(false) }

        val entries = remember(pinnedPkgs, hiddenPkgs, recentsPkgs, drawerSearch) {
            val pm = context.packageManager
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).map { ri ->
                Triple(
                    ri.loadLabel(pm).toString(),
                    ri.activityInfo.packageName,
                    ri.activityInfo.name
                )
            }
                .distinctBy { it.second }                       // dedupe by package
                .filter { it.second != context.packageName }    // hide Aura itself
                .filterNot { it.second in hiddenPkgs }
                .filter {
                    drawerSearch.isBlank() ||
                        it.first.contains(drawerSearch, true) ||
                        it.second.contains(drawerSearch, true)
                }
                .sortedBy { it.first.lowercase() }
        }
        val byPackage = remember(entries) { entries.associateBy { it.second } }
        val missing = remember(entries) {
            entries.filter { !IconLoader.hasCustomIcon(it.first, it.second) }
        }
        val groups = remember(entries) {
            entries.groupBy { it.first.firstOrNull()?.uppercaseChar() ?: '#' }
                .toSortedMap()
        }
        val listState = rememberLazyListState()
        // group letter -> first lazy item of that group (the row after its header)
        val letterIndex = remember(groups) {
            var item = 0
            val map = mutableMapOf<Char, Int>()
            groups.forEach { (letter, _) ->
                map[letter] = item + 1
                item += 2
            }
            map
        }

        fun launchApp(pkg: String, cls: String) {
            try {
                val i = android.content.Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(pkg, cls)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
                recentsPkgs = DrawerStore.recordRecent(context, pkg)
            } catch (_: Exception) {
                try {
                    context.packageManager.getLaunchIntentForPackage(pkg)
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
                    recentsPkgs = DrawerStore.recordRecent(context, pkg)
                } catch (_: Exception) {
                    android.widget.Toast.makeText(
                        context, "Can't open that app.", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            drawerOpen = false
        }

        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000))
                    .clickable { drawerOpen = false }
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.94f)
                    .orbGlow(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), 26.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(OrbTheme.GlassPanelSolid)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                // drag handle
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 6.dp)
                        .size(width = 44.dp, height = 3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0x47FFFFFF))
                        .clickable { drawerOpen = false }
                )
                // sticky search
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(OrbTheme.GlassFillSoft)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        BasicTextField(
                            value = drawerSearch,
                            onValueChange = { drawerSearch = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            cursorBrush = SolidColor(OrbTheme.Cyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                entries.firstOrNull()?.let { launchApp(it.second, it.third) }
                            }),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (drawerSearch.isEmpty()) Text(
                                    "Search apps...",
                                    color = Color.White.copy(alpha = 0.4f),
                                    fontSize = 14.sp
                                )
                                inner()
                            }
                        )
                    }
                    if (drawerSearch.isNotEmpty()) {
                        Text(
                            "✕", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp,
                            modifier = Modifier.clickable { drawerSearch = "" }.padding(10.dp)
                        )
                    }
                    Text(
                        "Missing Icons (${missing.size})",
                        color = if (missing.isEmpty()) Color.White.copy(alpha = 0.35f)
                        else OrbTheme.Amber.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clickable { showMissing = true }
                            .padding(horizontal = 6.dp, vertical = 10.dp)
                    )
                }
                if (hiddenPkgs.isNotEmpty()) {
                    Text(
                        "Hidden (${hiddenPkgs.size}) — show all",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clickable {
                                hiddenPkgs = DrawerStore.clearHidden(context)
                            }
                            .padding(vertical = 4.dp)
                    )
                }
                // Recent / Pinned row
                val quick = remember(pinnedPkgs, recentsPkgs, entries) {
                    (pinnedPkgs + recentsPkgs).distinct().take(5)
                }
                if (quick.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        quick.forEach { pkg ->
                            val app = byPackage[pkg] ?: return@forEach
                            Column(
                                Modifier.width(60.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(OrbTheme.GlassFillSofter)
                                        .clickable { launchApp(app.second, app.third) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppIcon(app.first, app.second)
                                }
                                Text(
                                    app.first,
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontSize = 9.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                // A-Z index + grouped grid
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(end = 16.dp),
                        state = listState
                    ) {
                        groups.forEach { (letter, apps) ->
                            item {
                                Text(
                                    letter.toString(),
                                    color = Color.White.copy(alpha = 0.45f),
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                            item {
                                apps.chunked(4).forEach { row ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        row.forEach { app ->
                                            Column(
                                                Modifier.weight(1f),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Box(
                                                    Modifier
                                                        .size(52.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(OrbTheme.GlassFillSofter)
                                                        .pointerInput(app.second) {
                                                            detectTapGestures(
                                                                onTap = { launchApp(app.second, app.third) },
                                                                onLongPress = { menuApp = app }
                                                            )
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    AppIcon(app.first, app.second)
                                                }
                                                Text(
                                                    app.first,
                                                    color = Color.White.copy(alpha = 0.72f),
                                                    fontSize = 12.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                    // A-Z rail
                    Column(
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        groups.keys.forEach { letter ->
                            Text(
                                letter.toString(),
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 9.sp,
                                modifier = Modifier
                                    .clickable {
                                        letterIndex[letter]?.let {
                                            listState.requestScrollToItem(it)
                                        }
                                    }
                                    .padding(vertical = 1.dp, horizontal = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // long-press menu
        val menu = menuApp
        if (menu != null) {
            Box(
                Modifier.fillMaxSize().background(Color(0x99000000))
                    .clickable { menuApp = null }
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(OrbTheme.GlassPanelSolid)
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(
                        menu.first,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 16.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Text(
                        menu.second,
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    listOf(
                        "Add to Sidebar" to { menuApp = null; slotChooserFor = menu },
                        if (menu.second in pinnedPkgs) "Unpin from Top" to {
                            pinnedPkgs = DrawerStore.togglePinned(context, menu.second)
                            menuApp = null
                        } else "Pin to Top" to {
                            pinnedPkgs = DrawerStore.togglePinned(context, menu.second)
                            menuApp = null
                        },
                        "App Info" to {
                            menuApp = null
                            launch(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", menu.second, null)
                                )
                            )
                        },
                        "Hide App" to {
                            hiddenPkgs = DrawerStore.toggleHidden(context, menu.second)
                            menuApp = null
                        }
                    ).forEach { (label, action) ->
                        Text(
                            label,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { action() }
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }

        // "Add to Sidebar": pick which rail slot this app takes
        val chooser = slotChooserFor
        if (chooser != null) {
            Box(
                Modifier.fillMaxSize().background(Color(0x99000000))
                    .clickable { slotChooserFor = null }
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(OrbTheme.GlassPanelSolid)
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(
                        "Add \"${chooser.first}\" to a rail slot",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 16.sp,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    slots.forEachIndexed { index, slot ->
                        Text(
                            "${index + 1}. ${slot.label}",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = slots.mapIndexed { i, _ ->
                                        if (i == index) SidebarSlot(
                                            id = chooser.second,
                                            label = chooser.first.take(12),
                                            kind = SidebarSlot.KIND_APP,
                                            packageName = chooser.second,
                                            className = chooser.third
                                        ) else slots[i]
                                    }
                                    persistSlots(next)
                                    slotChooserFor = null
                                }
                                .padding(vertical = 11.dp)
                        )
                    }
                }
            }
        }

        // Missing icons report
        if (showMissing) {
            val copyText = if (missing.isEmpty()) "All apps have custom icons."
            else missing.joinToString("\n") {
                "${it.first} — ${it.second} -> ${IconLoader.suggestedFileName(it.first)}"
            }
            Box(
                Modifier.fillMaxSize().background(Color(0x99000000))
                    .clickable { showMissing = false }
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.7f)
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(OrbTheme.GlassPanelSolid)
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Text(
                        "Missing icons (${missing.size})",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 17.sp
                    )
                    Text(
                        if (IconLoader.iconDirAccessible())
                            "Drop the suggested files into Download/aura-icons."
                        else "Can't read Download/aura-icons — grant All files access.",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Copy List",
                        color = OrbTheme.Cyan,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clickable {
                                val cm = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE
                                ) as android.content.ClipboardManager
                                cm.setPrimaryClip(
                                    android.content.ClipData.newPlainText(
                                        "aura_missing_icons", copyText
                                    )
                                )
                                android.widget.Toast.makeText(
                                    context, "Missing icons copied", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(vertical = 8.dp)
                    )
                    Log.i("AURA_DRAWER", "missing icons (${missing.size}):\n$copyText")
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(missing) { app ->
                            Column(Modifier.padding(vertical = 8.dp)) {
                                Text(
                                    app.first,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${app.second} -> ${IconLoader.suggestedFileName(app.first)}",
                                    color = Color.White.copy(alpha = 0.45f),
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

    // Chat34: slot picker — long-press a rail slot, or tap the Edit trigger.
    val editing = editingIndex
    if (editing != null) {
        val isAppend = editing >= slots.size
        val apps = remember {
            val pm = context.packageManager
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                if (pkg == context.packageName) null
                else Triple(ri.loadLabel(pm).toString(), pkg, ri)
            }
                .distinctBy { it.second }
                .sortedBy { it.first.lowercase() }
        }
        val filtered = if (slotSearch.isBlank()) apps
        else apps.filter {
            it.first.contains(slotSearch, true) || it.second.contains(slotSearch, true)
        }

        fun assignSlot(slot: SidebarSlot) {
            val next = when {
                isAppend && slots.size < SidebarStore.MAX_SLOTS -> slots + slot
                !isAppend -> slots.mapIndexed { i, s -> if (i == editing) slot else s }
                else -> slots
            }
            persistSlots(next)
            editingIndex = null
            slotSearch = ""
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xCC000000))
                .clickable { editingIndex = null }
        ) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(OrbTheme.GlassPanelStrong)
                    .clickable(enabled = false) {}
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isAppend) "Add rail slot" else "Customize slot",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 17.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isAppend && slots.size > 1) {
                        Text(
                            "▲", color = OrbTheme.Cyan, fontSize = 16.sp,
                            modifier = Modifier
                                .clickable {
                                    if (editing > 0) {
                                        val next = slots.toMutableList()
                                        val tmp = next[editing]
                                        next[editing] = next[editing - 1]
                                        next[editing - 1] = tmp
                                        persistSlots(next)
                                        editingIndex = editing - 1
                                    }
                                }
                                .padding(8.dp)
                        )
                        Text(
                            "▼", color = OrbTheme.Cyan, fontSize = 16.sp,
                            modifier = Modifier
                                .clickable {
                                    if (editing < slots.size - 1) {
                                        val next = slots.toMutableList()
                                        val tmp = next[editing]
                                        next[editing] = next[editing + 1]
                                        next[editing + 1] = tmp
                                        persistSlots(next)
                                        editingIndex = editing + 1
                                    }
                                }
                                .padding(8.dp)
                        )
                    }
                    if (!isAppend) {
                        Text(
                            "Clear", color = OrbTheme.Amber, fontSize = 13.sp,
                            modifier = Modifier
                                .clickable {
                                    persistSlots(slots.filterIndexed { i, _ -> i != editing })
                                    editingIndex = null
                                }
                                .padding(8.dp)
                        )
                    }
                    Text(
                        "✕", color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp,
                        modifier = Modifier
                            .clickable { editingIndex = null; slotSearch = "" }
                            .padding(8.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                // search
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OrbTheme.GlassFillSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = slotSearch,
                        onValueChange = { slotSearch = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                        cursorBrush = SolidColor(OrbTheme.Cyan),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (slotSearch.isEmpty()) {
                                Text(
                                    "Search apps...",
                                    color = Color.White.copy(alpha = 0.4f),
                                    fontSize = 14.sp
                                )
                            }
                            inner()
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                // built-in actions
                Text(
                    "Quick actions",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SidebarStore.builtinActions.forEach { action ->
                        Text(
                            action.label,
                            color = OrbTheme.Cyan,
                            fontSize = 12.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(OrbTheme.GlassFillSofter)
                                .clickable { assignSlot(action.copy(label = action.label.take(12))) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                // apps
                Text(
                    "Apps",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(4.dp))
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filtered) { (label, pkg, _) ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    assignSlot(
                                        SidebarSlot(
                                            id = pkg,
                                            label = label.take(12),
                                            kind = SidebarSlot.KIND_APP,
                                            packageName = pkg
                                        )
                                    )
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                label,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                pkg,
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    "Reset rail to defaults",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable {
                            persistSlots(SidebarStore.defaults())
                            editingIndex = null
                        }
                        .padding(vertical = 10.dp)
                )
            }
        }
    }
}

/** Chat34: drawer app icon — custom file, system icon, or monogram. */
@Composable
private fun AppIcon(label: String, packageName: String) {
    val context = LocalContext.current
    val icon = IconLoader.customIcon(label, packageName)
        ?: IconLoader.systemIcon(context, packageName)
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = label,
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
        )
    } else {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(OrbTheme.GlassFillSofter)
                .border(1.dp, OrbTheme.BorderSubtle, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label.take(1).uppercase(),
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 20.sp,
                fontWeight = FontWeight.Light
            )
        }
    }
}

/**
 * One labeled sidebar tile: a 44dp glass box with a centered 22dp glyph
 * (same footprint as the mic) plus a small text label under it.
 * The CALLER supplies the interaction (click / combinedClickable) via
 * [modifier] — never both a pointerInput and a clickable on one tile:
 * the inner clickable consumes the tap and the tile goes dead (Chat34 fix).
 */
@Composable
private fun SidebarTile(
    label: String,
    modifier: Modifier = Modifier,
    glyph: @Composable () -> Unit
) {
    Column(
        modifier
            .padding(vertical = 3.dp)
            .width(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(OrbTheme.GlassFillSofter)
            .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(14.dp)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { glyph() }
        Text(
            label,
            color = OrbTheme.Cyan.copy(alpha = 0.85f),
            fontSize = 9.sp,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 5.dp)
        )
    }
}

/**
 * Chat34: a rail slot — ONE gesture modifier for both tap and long-press
 * (a pointerInput next to a clickable on the same node dead-taps; that was
 * the "side buttons not working" bug). The tile itself adds no interaction,
 * so this detector owns the gestures cleanly.
 */
@Composable
private fun RailSlot(slot: SidebarSlot, onTap: () -> Unit, onLongPress: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    SidebarTile(
        slot.label,
        modifier = Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            onLongClick = onLongPress,
            onClick = onTap
        )
    ) {
        SlotGlyph(slot)
    }
}

/** Glyph for a slot: default ids draw the original dock icons; actions and
 *  custom apps get text glyphs / monograms (no icon assets needed). */
@Composable
private fun SlotGlyph(slot: SidebarSlot) {
    when {
        slot.id == "phone" -> Canvas(Modifier.size(22.dp)) {
            drawDockIcon(DockIcon.PHONE, OrbTheme.Cyan)
        }
        slot.id == "text" -> Canvas(Modifier.size(22.dp)) {
            drawDockIcon(DockIcon.MESSAGE, OrbTheme.Cyan)
        }
        slot.id == "web" -> Canvas(Modifier.size(22.dp)) {
            drawDockIcon(DockIcon.GLOBE, OrbTheme.Cyan)
        }
        slot.id == "camera" -> Canvas(Modifier.size(22.dp)) {
            drawDockIcon(DockIcon.CAMERA, OrbTheme.Cyan)
        }
        slot.actionId == SidebarSlot.ACTION_NEW_CHAT ->
            Text("✎", color = OrbTheme.Cyan, fontSize = 15.sp)
        slot.actionId == SidebarSlot.ACTION_CHATS ->
            Text("☰", color = OrbTheme.Cyan, fontSize = 15.sp)
        slot.actionId == SidebarSlot.ACTION_VOICE -> CommandIcon(sendMode = false)
        slot.actionId == SidebarSlot.ACTION_TERMUX || slot.id == "termux" ->
            Text(">_", color = OrbTheme.Cyan, fontSize = 15.sp)
        slot.kind == SidebarSlot.KIND_APP -> Text(
            slot.label.take(1).uppercase(),
            color = OrbTheme.Cyan,
            fontSize = 16.sp
        )
    }
}

/**
 * Chat33: the Chats view (design spec Screen 2) — reached from the main
 * screen's header. Back arrow returns to the main screen.
 */
@Composable
fun ChatsScreen(
    conversations: List<ChatHistoryStore.Conversation>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit = {},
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
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "←", color = OrbTheme.Cyan, fontSize = 20.sp,
                    modifier = Modifier
                        .clickable { onBack() }
                        .padding(end = 14.dp)
                )
                Text(
                    "Chats",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 22.sp
                )
            }
            // + New chat
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(OrbTheme.GlassFillSofter)
                    .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(14.dp))
                    .clickable { onNew() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("+", color = OrbTheme.Cyan, fontSize = 18.sp)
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
                            .background(OrbTheme.GlassFillSofter)
                            .border(1.dp, OrbTheme.GlassBorder, RoundedCornerShape(14.dp))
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
        val col = OrbTheme.Cyan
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