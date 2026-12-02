package com.aetheria.aura

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.ViewModel
import androidx.lifecycle.viewmodel.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.inference.InferenceManager
import com.aetheria.aura.net.HermesClient
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

class MainActivity : ComponentActivity() {

    private val inferenceManager: InferenceManager by viewModels()
    private val scope = rememberCoroutineScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val pm = packageManager
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }
                var lastBackend by remember { mutableStateOf<String>("Initializing...") }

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
                            lastBackend = "${result.source} (${result.backend?.name ?: "N/A"}) in ${result.latencyMs}ms"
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
                            lastBackend = "ScreenRead: ${result.backend.name} in ${result.latencyMs}ms"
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