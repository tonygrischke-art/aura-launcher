package com.aetheria.aura

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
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
                            lastBackend = "${result.source} (${result.backend ?: "N/A"} / ${result.computeUnit ?: "N/A"}) in ${result.latencyMs}ms"
                            val execResult = ActionExecutor.execute(
                                com.aetheria.aura.actions.AuraAction.parse("{\"action\":\"open_app\",\"args\":{\"target\":\"$cmd\"}}"),
                                pm
                            )
                            delay(900)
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
                            // Create a test bitmap (in real use, capture screen via MediaProjection)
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
                    onMic = { testScreenRead() }, // Mic button triggers screen read test
                    status = "${status ?: ""}\nBackend: $lastBackend"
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