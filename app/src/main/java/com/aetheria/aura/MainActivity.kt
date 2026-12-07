package com.aetheria.aura

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.actions.ActionResult
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.avatar.AuraMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty()) return
                    input = ""
                    status = null
                    scope.launch {
                        phase = AuraMood.THINKING
                        try {
                            val action = withContext(Dispatchers.Default) {
                                GenieXInferenceEngine.generateResponse(cmd)
                            }
                            phase = AuraMood.ACTING
                            when (val result = ActionExecutor.execute(this@MainActivity, action, packageManager)) {
                                is ActionResult.Success -> status = "Done: ${result.message ?: "action completed"}"
                                is ActionResult.Error -> {
                                    phase = AuraMood.ERROR
                                    status = result.reason
                                }
                            }
                            delay(900)
                        } catch (e: Exception) {
                            phase = AuraMood.ERROR
                            status = "Error: ${e.message}"
                            delay(900)
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                val shown = if (phase != AuraMood.IDLE) phase
                else if (focused) AuraMood.LISTENING
                else AuraMood.IDLE
                AuraHomeScreen(shown, input, { input = it }, { submit() }, { focused = it }, { }, status)
            }
        }
    }
}

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF00E5FF),
        secondary = Color(0xFF8B5CF6),
        surface = Color(0xFF000000),
        error = Color(0xFFFF4D1A),
        onPrimary = Color.Black,
        onSecondary = Color.Black,
        onSurface = Color.White,
        onError = Color.White,
    )
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        shapes = Shapes(),
        content = content
    )
}