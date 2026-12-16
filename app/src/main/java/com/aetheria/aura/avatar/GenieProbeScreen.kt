package com.aetheria.aura.avatar

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.bean.ChatMessage
import com.geniex.sdk.bean.ComputeUnitValue
import com.geniex.sdk.bean.GenerationConfig
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.LlmStreamResult
import com.geniex.sdk.bean.ModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * GenieX probe: load the staged QAIRT GenieX bundle (Qwen3-1.7B, w4a16,
 * SM8850-compiled) through the Qualcomm GenieX Android SDK on the NPU and
 * run one fixed question, "What is gravity?" — the same prompt the bundle's
 * own sample_prompt.txt uses. Everything is shown raw: init, load, template,
 * first token, stream, timings, errors.
 *
 * Flow mirrors Qualcomm's BSD-3-Clause reference app (ai-hub-apps/
 * geniex_chat_android) with attribution.
 */

private const val BUNDLE_DIR_NAME = "geniex/qwen3-1.7b"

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
            "Stage: files/$BUNDLE_DIR_NAME (genie_config.json + partN_of_4.bin + tokenizer.json)",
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
                        val t0 = System.currentTimeMillis()
                        try {
                            // --- Step 1: SDK init ---
                            log("init: GenieXSdk…")
                            val initOk = withContext(Dispatchers.IO) {
                                suspendCancellableCoroutine { cont ->
                                    GenieXSdk.getInstance().init(context,
                                        object : GenieXSdk.InitCallback {
                                            override fun onSuccess() { cont.resume(true) }
                                            override fun onFailure(reason: String) {
                                                log("init FAILED: $reason")
                                                cont.resume(false)
                                            }
                                        })
                                }
                            }
                            if (!initOk) return@launch
                            log("init ok (+${System.currentTimeMillis() - t0} ms)")

                            // --- Step 2: locate the staged bundle ---
                            val dir = File(context.filesDir, BUNDLE_DIR_NAME)
                            val cfg = File(dir, "genie_config.json")
                            val tok = File(dir, "tokenizer.json")
                            if (!cfg.exists() || !tok.exists()) {
                                log("BUNDLE MISSING: ${cfg.absolutePath} exists=${cfg.exists()}, tokenizer=${tok.exists()}")
                                return@launch
                            }
                            log("bundle ok: ${dir.absolutePath} " +
                                "(${cfg.length()} B cfg, ${tok.length()} B tokenizer, " +
                                "parts=${dir.listFiles()?.count { it.name.endsWith(".bin") }})")

                            // --- Step 3: create the LLM wrapper (qairt runtime, NPU) ---
                            val tLoad = System.currentTimeMillis()
                            val input = LlmCreateInput(
                                model_path = cfg.absolutePath,
                                tokenizer_path = tok.absolutePath,
                                config = ModelConfig(nCtx = 0, nGpuLayers = 0),
                                runtime_id = "qairt",
                                compute_unit = ComputeUnitValue.NPU.value,
                            )
                            log("load: runtime=qairt compute=${ComputeUnitValue.NPU.value} nCtx=0 …")
                            // 0.12.0: build() is suspend and returns Result<LlmWrapper>.
                            val wrapper = withContext(Dispatchers.IO) {
                                LlmWrapper.builder()
                                    .llmCreateInput(input)
                                    .build()
                            }.getOrElse { e ->
                                log("load FAILED: ${e.javaClass.simpleName}: ${e.message}")
                                return@launch
                            }
                            log("load ok (+${System.currentTimeMillis() - tLoad} ms)")

                            // --- Step 4: chat template + one fixed question ---
                            val q = "What is gravity? Keep the answer under ten words."
                            val formatted = withContext(Dispatchers.IO) {
                                wrapper.applyChatTemplate(
                                    arrayOf(ChatMessage("user", q)),
                                    null,
                                    false,
                                )
                            }.getOrElse { e ->
                                log("template FAILED: ${e.javaClass.simpleName}: ${e.message}")
                                return@launch
                            }.formattedText
                            log("template ok (${formatted.length} chars): \\n$formatted")

                            // --- Step 5: stream the answer ---
                            log("generate: maxTokens=256 …")
                            val tGen = System.currentTimeMillis()
                            withContext(Dispatchers.IO) {
                                wrapper.generateStreamFlow(
                                    prompt = formatted,
                                    config = GenerationConfig(maxTokens = 256),
                                ).collect { r ->
                                    when (r) {
                                        is LlmStreamResult.Token -> {
                                            if (firstTokenMs == 0L)
                                                firstTokenMs = System.currentTimeMillis() - tGen
                                            answer += r.text
                                        }
                                        is LlmStreamResult.Completed -> {
                                            log("stream Completed (+${System.currentTimeMillis() - tGen} ms)")
                                        }
                                        is LlmStreamResult.Error -> {
                                            log("stream FAILED: ${r.throwable}")
                                        }
                                    }
                                }
                            }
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