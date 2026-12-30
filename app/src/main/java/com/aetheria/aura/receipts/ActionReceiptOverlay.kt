package com.aetheria.aura.receipts

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Translucent bottom overlay for the Action Receipt Stack:
 *
 *  - a new receipt appears as a slim card (label · duration · Undo) and fades after 3s
 *  - swiping the card sideways dismisses it early
 *  - once faded, a small "Receipts · n" pill remains; tapping it opens the history stack
 *  - the stack lists everything still held (cap 20), each row swipe-free with Undo / dismiss
 *
 * Purely visual: all state lives in [ActionReceipts]. No chat bubbles are created here.
 */
@Composable
fun ActionReceiptOverlay(modifier: Modifier = Modifier) {
    val receipts by ActionReceipts.receipts.collectAsStateWithLifecycle()
    val latest = receipts.firstOrNull()

    var expanded by remember { mutableStateOf(false) }
    var transientId by remember { mutableStateOf<Long?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    // Auto-fade the transient card 3s after the newest receipt arrives.
    LaunchedEffect(latest?.id) {
        val id = latest?.id ?: return@LaunchedEffect
        transientId = id
        kotlinx.coroutines.delay(3_000)
        if (transientId == id) transientId = null
    }
    // Undo outcomes are shown briefly in the same spot.
    LaunchedEffect(notice) {
        if (notice != null) {
            kotlinx.coroutines.delay(2_500)
            notice = null
        }
    }
    // If the list empties (cleared / all undone), collapse the panel.
    LaunchedEffect(receipts.isEmpty()) {
        if (receipts.isEmpty()) expanded = false
    }

    val transient = receipts.firstOrNull { it.id == transientId }

    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 158.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            val n = notice
            if (n != null) {
                NoticePill(n)
            } else if (expanded) {
                ReceiptStack(
                    receipts = receipts,
                    onUndo = { id -> notice = ActionReceipts.undo(id) },
                    onDismiss = { id -> ActionReceipts.remove(id) },
                    onClear = { ActionReceipts.clear() },
                    onClose = { expanded = false }
                )
            } else if (transient != null) {
                TransientCard(
                    receipt = transient,
                    onUndo = { notice = ActionReceipts.undo(it.id) },
                    onDismiss = {
                        ActionReceipts.remove(it.id)
                        transientId = null
                    },
                    onExpand = { expanded = true }
                )
            } else if (receipts.isNotEmpty()) {
                // Faded state: a minimal pill keeps the stack reachable.
                Box(
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .background(Color(0xB31E1E1E))
                        .clickable { expanded = true }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Receipts · ${receipts.size}", color = Color(0xFF00E5FF), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp))
                }
            }
        }
    }
}

@Composable
private fun NoticePill(text: String) {
    Box(
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(Color(0xE6212121))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(text, color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
    }
}

@Composable
private fun TransientCard(
    receipt: ActionReceipt,
    onUndo: (ActionReceipt) -> Unit,
    onDismiss: (ActionReceipt) -> Unit,
    onExpand: () -> Unit
) {
    var dragX by remember(receipt.id) { mutableStateOf(0f) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .offset(x = dragX.dp)
            .clip(shape)
            .background(Color(0xE6212121))
            .border(1.dp, Color(0x3300E5FF), shape)
            .pointerInput(receipt.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (kotlin.math.abs(dragX) > 110f) onDismiss(receipt) else dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                    onHorizontalDrag = { _, dx -> dragX += dx / density }
                )
            }
            .clickable { onExpand() }
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(receipt.label, color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp))
            Text(
                "${receipt.durationMs} ms" + if (receipt.undo != null) " · swipe to dismiss" else "",
                color = Color(0x99FFFFFF),
                fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)
            )
        }
        if (receipt.undo != null) {
            TextButton(onClick = { onUndo(receipt) }) {
                Text("Undo", color = Color(0xFF00E5FF))
            }
        }
    }
}

@Composable
private fun ReceiptStack(
    receipts: List<ActionReceipt>,
    onUndo: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    val listState = rememberLazyListState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .clip(shape)
            .background(Color(0xF01A1A1A))
            .border(1.dp, Color(0x2200E5FF), shape)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Action receipts", color = Color(0xFF00E5FF), fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear", color = Color(0xCCFFFFFF), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)) }
            TextButton(onClick = onClose) { Text("Close", color = Color(0xCCFFFFFF), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)) }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
            items(receipts, key = { it.id }) { r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.label, color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
                        Text(
                            "${formatTime(r.at)} · ${r.durationMs} ms",
                            color = Color(0x80FFFFFF),
                            fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)
                        )
                    }
                    if (r.undo != null) {
                        TextButton(onClick = { onUndo(r.id) }) { Text("Undo", color = Color(0xFF00E5FF), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)) }
                    }
                    TextButton(onClick = { onDismiss(r.id) }) { Text("✕", color = Color(0x99FFFFFF), fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)) }
                }
                androidx.compose.material3.HorizontalDivider(color = Color(0x14FFFFFF))
            }
        }
    }
}

private fun formatTime(at: Long): String =
    DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.SECOND_IN_MILLIS).toString()
