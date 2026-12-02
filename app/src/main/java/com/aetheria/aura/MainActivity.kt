package com.aetheria.aura

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.geniex.InferenceManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope

class MainActivity : ComponentActivity() {

    private val inferenceManager by lazy { InferenceManager.getInstance(this) }
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val roleManager by lazy { getSystemService(android.app.role.RoleManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }

                // Real init/model state - no silent "Initializing..." anymore
                var initStatus by remember { mutableStateOf<String>("Initializing GenieX...") }
                var loadLabel by remember { mutableStateOf<String?>(null) }
                var canSetHome by remember { mutableStateOf(false) }
                var lastResultLine by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    while (true) {
                        val rm = roleManager
                        canSetHome = rm != null &&
                            rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) &&
                            !rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
                        delay(2000)
                    }
                }

                fun requestHomeRole() {
                    val rm = roleManager ?: return
                    if (rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                        startActivity(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME))
                    }
                }

                LaunchedEffect(Unit) {
                    val sdkReady = inferenceManager.waitForInitialization(15000)
                    if (inferenceManager.isInitFailed()) {
                        initStatus = "Init failed: ${inferenceManager.getInitError() ?: "unknown"}"
                    } else if (!sdkReady) {
                        initStatus = "GenieX init timeout — check logcat"
                    }
                    while (true) {
                        val p = inferenceManager.modelProgress.value
                        initStatus = when {
                            inferenceManager.isInitFailed() ->
                                "Init failed: ${inferenceManager.getInitError() ?: "unknown"}"
                            inferenceManager.isLocalAvailable() -> {
                                val model = inferenceManager.getActiveModelId() ?: "?"
                                val backend = inferenceManager.getActiveBackend() ?: "?"
                                val cu = inferenceManager.getActiveComputeUnit() ?: "?"
                                "Ready: $model on $backend/$cu" + (lastResultLine?.let { " · $it" } ?: "")
                            }
                            p in 0..100 -> "Importing model bundle: $p%"
                            p == 101 -> "Loading model into runtime..."
                            p == 103 -> "Load failed: ${inferenceManager.getLoadError() ?: "unknown"}"
                            else ->
                                if (inferenceManager.isInitFailed().not() && inferenceManager.bundledModelZip() != null)
                                    "Model bundle found — waiting for import..."
                                else "No model loaded"
                        }
                        loadLabel =
                            if (!inferenceManager.isLocalAvailable() &&
                                p != 101 && (p < 0 || p >= 100) &&
                                inferenceManager.bundledModelZip() != null
                            ) "Load model (QNN · NPU)" else null
                        delay(400)
                    }
                }

                fun loadModel() {
                    val zip = inferenceManager.bundledModelZip() ?: return
                    scope.launch {
                        phase = AuraMood.THINKING
                        try {
                            inferenceManager.importAndLoadModel(localPath = zip.absolutePath)
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty()) return
                    input = ""
                    status = null
                    scope.launch {
                        phase = AuraMood.THINKING
                        try {
                            val result = inferenceManager.generateResponse(cmd)
                            phase = if (result.text.startsWith("Error:")) AuraMood.ERROR else AuraMood.SPEAKING
                            lastResultLine = "${result.tokensGenerated} tok · ttft ${result.ttftMs}ms · " +
                                "%.1f".format(result.tokensPerSec) + " tok/s · ${result.latencyMs}ms"
                            status = result.text
                            delay(1200)
                        } catch (e: Exception) {
                            phase = AuraMood.ERROR
                            status = "Error: ${e.message}"
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                fun testScreenRead() {
                    scope.launch {
                        phase = AuraMood.THINKING
                        try {
                            val testBitmap = Bitmap.createBitmap(448, 448, Bitmap.Config.ARGB_8888)
                            val result = inferenceManager.analyzeScreen(testBitmap)
                            phase = AuraMood.SPEAKING
                            lastResultLine = "ScreenRead: ${result.latencyMs}ms"
                            status = result.description
                            delay(1200)
                        } catch (e: Exception) {
                            status = "ScreenRead Error: ${e.message}"
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                val shown = if (phase != AuraMood.IDLE) phase else if (focused) AuraMood.LISTENING else AuraMood.IDLE
                val actions = buildList {
                    loadLabel?.let { add(com.aetheria.aura.avatar.AuraStatusAction(it) { loadModel() }) }
                    if (canSetHome) add(com.aetheria.aura.avatar.AuraStatusAction("Set as default launcher") { requestHomeRole() })
                }
                AuraHomeScreen(
                    mood = shown,
                    input = input,
                    onInputChange = { input = it },
                    onSubmit = { submit() },
                    onFocusChange = { focused = it },
                    onMic = { testScreenRead() },
                    status = "${status ?: ""}\n$initStatus",
                    statusActions = actions
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    val colors = androidx.compose.material3.darkColorScheme(
        primary = Color(0xFF00E5FF),
        secondary = Color(0xFF8B5CF6),
        surface = Color(0xFF000000),
        error = Color(0xFFFF4D1A),
        onPrimary = Color.Black,
        onSecondary = Color.Black,
        onSurface = Color.White,
        onError = Color.White,
    )
    androidx.compose.material3.MaterialTheme(
        colorScheme = colors,
        typography = androidx.compose.material3.Typography(),
        shapes = androidx.compose.material3.Shapes(),
        content = content
    )
}