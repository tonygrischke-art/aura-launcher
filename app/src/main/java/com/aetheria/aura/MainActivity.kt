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
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.geniex.InferenceManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope

class MainActivity : ComponentActivity() {

    private val inferenceManager by lazy { InferenceManager.getInstance(this) }
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val pm = packageManager
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }
                var lastBackend by remember { mutableStateOf<String>("Initializing GenieX...") }

                // Check initialization status periodically
                var initStatus by remember { mutableStateOf<String>("Initializing GenieX...") }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(500)
                        if (inferenceManager.isInitFailed()) {
                            initStatus = "Init failed: ${inferenceManager.getInitError() ?: "unknown"}"
                        } else if (inferenceManager.isLocalAvailable()) {
                            val backend = inferenceManager.getActiveBackend() ?: "N/A"
                            val computeUnit = inferenceManager.getActiveComputeUnit() ?: "N/A"
                            initStatus = "Ready: $backend / $computeUnit"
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
                            phase = AuraMood.ACTING
                            val backendInfo = result.backend ?: "N/A"
                            val computeInfo = result.computeUnit ?: "N/A"
                            lastBackend = "$backendInfo / $computeInfo in ${result.latencyMs}ms"
                            val execResult = ActionExecutor.execute(
                                AuraAction.parse("{\"action\":\"open_app\",\"args\":{\"target\":\"$cmd\"}}"),
                                pm
                            )
                            delay(900)
                            // Handle Unknown action - show raw text
                            status = result.text
                        } catch (e: Exception) {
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
                            phase = AuraMood.ACTING
                            lastBackend = "ScreenRead: ${result.backend} / ${result.computeUnit} in ${result.latencyMs}ms"
                            status = result.description
                            delay(900)
                        } catch (e: Exception) {
                            status = "ScreenRead Error: ${e.message}"
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                val shown = if (phase != AuraMood.IDLE) phase else if (focused) AuraMood.LISTENING else AuraMood.IDLE
                AuraHomeScreen(
                    mood = shown,
                    input = input,
                    onInputChange = { input = it },
                    onSubmit = { submit() },
                    onFocusChange = { focused = it },
                    onMic = { testScreenRead() },
                    status = "${status ?: ""}\n$initStatus"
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