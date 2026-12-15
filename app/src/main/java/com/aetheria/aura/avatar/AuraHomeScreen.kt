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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.core.graphics.PathParser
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

/** Thin-stroke icons parsed from SVG path data and drawn on a Canvas (24x24 viewport). */
private fun iconPaths(vararg data: String): List<Path> =
    data.map { PathParser.createPathFromPathData(it).asComposePath() }

private val PhoneIconPaths: List<Path> by lazy {
    iconPaths("M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z")
}
private val MessageIconPaths: List<Path> by lazy {
    iconPaths("M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z")
}
private val GlobeIconPaths: List<Path> by lazy {
    iconPaths(
        "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2z",
        "M2 12h20",
        "M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z"
    )
}
private val CameraIconPaths: List<Path> by lazy {
    iconPaths(
        "M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z",
        "M12 9a4 4 0 1 0 0 8 4 4 0 0 0 0-8z"
    )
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
                        .padding(bottom = 24.dp),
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

        // 84dp glass dock: phone / messages / internet / camera
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(GlassBg)
                    .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DockButton(PhoneIconPaths, "Phone") { launch(Intent(Intent.ACTION_DIAL)) }
                DockButton(MessageIconPaths, "Messages") {
                    launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
                }
                DockButton(GlobeIconPaths, "Internet") {
                    // Target the default browser explicitly so there is no chooser
                    // and no silent failure; fall back to any browser if it is gone.
                    val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).apply {
                        setPackage("com.android.chrome")
                    }
                    if (view.resolveActivity(context.packageManager) == null) {
                        view.setPackage(null)
                    }
                    launch(view)
                }
                DockButton(CameraIconPaths, "Camera") {
                    launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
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

        // Swipe-up handle: opens the app drawer
        Box(
            Modifier
                .padding(top = 15.dp)
                .size(width = 120.dp, height = 16.dp)
                .clickable { drawerOpen = true },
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
private fun DockButton(paths: List<Path>, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.size(27.dp)) {
            val s = size.minDimension / 24f
            scale(s) {
                paths.forEach { p ->
                    drawPath(
                        p,
                        Color(0xFFE2E8F0).copy(alpha = 0.92f),
                        style = Stroke(
                            width = 1.6f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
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