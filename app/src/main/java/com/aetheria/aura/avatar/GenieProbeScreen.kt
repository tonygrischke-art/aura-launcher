package com.aetheria.aura.avatar

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.BuildConfig
import com.aetheria.aura.geniex.GenieXInferenceEngine
import kotlinx.coroutines.launch

/**
 * GenieX probe: runs one fixed question through the SHARED GenieX engine
 * singleton (the same one the main chat uses) — the staged QAIRT bundle
 * (Qwen3-1.7B, w4a16, SM8850-compiled) on the NPU. Never creates a second
 * model copy: the probe only calls ensureLoaded()/chatOnce() on the shared
 * instance. Everything is shown raw: load, first token, stream, timings.
 */
@Composable
fun GenieProbeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember { mutableStateListOf<String>() }
    var running by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf("") }
    var firstTokenMs by remember { mutableStateOf(0L) }

    fun log(s: String) {
        lines.add(s)
        Log.i("AURA_GENIE_PROBE", s)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("←", color = AuraColors.Cyan, fontSize = 22.sp,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onBack() }
                    .padding(6.dp))
            Spacer(Modifier.size(10.dp))
            Text(
                "Genie Probe — Qwen3-1.7B / NPU",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(BuildConfig.VERSION_NAME, color = Color.White.copy(alpha = 0.3f), fontSize = 11.sp)
        }

        Text(
            "Shared engine · files/${GenieXInferenceEngine.BUNDLE_DIR_NAME} " +
                "(genie_config.json + partN_of_4.bin + tokenizer.json)",
            color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp
        )
        Spacer(Modifier.height(8.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AuraColors.Cyan.copy(alpha = 0.16f))
                .clickable(enabled = !running) {
                    running = true
                    answer = ""
                    firstTokenMs = 0L
                    lines.clear()
                    scope.launch {
                        val engine = GenieXInferenceEngine.getInstance(context)
                        val t0 = System.currentTimeMillis()
                        try {
                            // --- Step 1: load the model ONCE through the shared engine ---
                            log("engine: ensureLoaded (shared singleton) …")
                            val loadMs = try {
                                engine.ensureLoaded()
                            } catch (e: Throwable) {
                                log("load FAILED: ${e.javaClass.simpleName}: ${e.message}")
                                return@launch
                            }
                            if (loadMs > 0) {
                                log("load ok (+$loadMs ms) — first load this process")
                            } else {
                                log("load reused — model already resident (no second copy)")
                            }

                            // --- Step 2: one fixed question, history untouched ---
                            val q = "What is gravity? Keep the answer under ten words."
                            log("generate: chatOnce(\"$q\") …")
                            val reply = try {
                                engine.chatOnce(q) { token ->
                                    if (firstTokenMs == 0L)
                                        firstTokenMs = System.currentTimeMillis() - t0
                                    answer += token
                                }
                            } catch (e: Throwable) {
                                log("EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
                                return@launch
                            }
                            log("stream completed · rawChars=${reply.rawText.length}")
                            answer = reply.text
                            log(reply.statsLine)
                            log("DONE (+${System.currentTimeMillis() - t0} ms total)" +
                                " firstToken=${firstTokenMs}ms chars=${answer.length}")
                        } catch (e: Exception) {
                            log("EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
                        } finally {
                            running = false
                        }
                    }
                }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (running) "Probing…" else "Run probe",
                color = AuraColors.Cyan, fontSize = 15.sp, fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("Answer", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        SelectionContainer {
            Text(
                answer.ifEmpty { "—" },
                color = Color.White, fontSize = 15.sp,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }
        Text(
            if (firstTokenMs > 0) "first token: ${firstTokenMs} ms" else "",
            color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp
        )

        Spacer(Modifier.height(10.dp))
        Text("Raw log", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        SelectionContainer {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                lines.forEach { l ->
                    Text(
                        l,
                        color = when {
                            l.contains("FAILED") || l.contains("EXCEPTION") -> Color(0xFFF87171)
                            l.startsWith("DONE") -> Color(0xFF4ADE80)
                            else -> Color(0xFF94A3B8)
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(vertical = 1.dp)
                    )
                }
            }
        }
    }
}