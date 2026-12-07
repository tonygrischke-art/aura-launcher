package com.aetheria.aura

import android.os.Bundle
import androidx.activity.compose.setContent
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.AuraHomeScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.InferenceManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.fillMaxSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val pm = packageManager
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()

                fun submit() {
                    val cmd = input.trim(); if (cmd.isEmpty()) return
                    input = ""
                    status = null
                    scope.launch {
                        phase = AuraMood.THINKING
                        try {
                            // Send command to inference engine
                            val rawResponse = InferenceManager.generateResponse(cmd)
                            // Parse the model's response into an AuraAction
                            val action = AuraAction.parseFromModelText(rawResponse)
                            phase = AuraMood.ACTING
                            val execResult = ActionExecutor.execute(this, action, pm)
                            when (execResult) {
                                is ActionResult.Success -> {
                                    status = "Done: ${execResult.message ?: "action completed"}"
                                }
                                is ActionResult.Error -> {
                                    phase = AuraMood.ERROR
                                    status = "Error: ${execResult.reason}"
                                }
                                else -> {
                                    phase = AuraMood.ERROR
                                    status = "Error: Unknown action result"
                                }
                            }
                            delay(900)
                        } catch (e: Exception) {
                            phase = AuraMood.ERROR
                            status = "Inference unreachable: ${e.message}"
                        } finally {
                            phase = AuraMood.IDLE
                        }
                    }
                }

                val shown = if (phase != AuraMood.IDLE) phase
                else if (focused) AuraMood.LISTENING
                else AuraMood.IDLE
                AuraHomeScreen(shown, input, { input = it }, { submit() }, { focused = it }, { /* mic: UI only */ }, status)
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
        typography = androidx.compose.material3.Typography(),
        shapes = androidx.compose.material3.Shapes(),
        content = content
    )
}