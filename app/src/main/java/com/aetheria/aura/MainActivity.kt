package com.aetheria.aura

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.ChatMessage
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.avatar.NvidiaSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuraPrefs.init(this)

        // NPU model lives in app-private storage; it is pushed there once from the
        // staging copy (not bundled in the APK — bundling added 1.3 GB to every build).
        val modelAbsolutePath = File(filesDir, GenieXInferenceEngine.NPU_MODEL_FILE_NAME).absolutePath
        
        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                val messages = remember { mutableStateListOf<ChatMessage>() }
                val scope = rememberCoroutineScope()

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty() || busy) return
                    input = ""
                    status = null
                    messages.add(ChatMessage(fromUser = true, text = cmd))

                    // A pending "text Alice" is waiting for the message body: the body is
                    // the message text, not a command, so it is handled locally.
                    if (Commands.hasPendingText()) {
                        val body = Commands.run(this@MainActivity, cmd)
                        if (body != null) {
                            messages.add(ChatMessage(fromUser = false, text = body))
                            return
                        }
                    }

                    // Code-first routing: a command the code can parse is run here and
                    // never reaches the model. Everything else is conversation and goes
                    // to the chat model, which is never asked to produce an action.
                    when (val routed = CommandRouter.route(cmd)) {
                        is RoutedCommand.Local -> {
                            val out = CommandRouter.run(this@MainActivity, routed)
                            Log.i(GenieXInferenceEngine.NPU_TAG, "local command: ${routed.kind} '${routed.target}' -> $out")
                            messages.add(ChatMessage(fromUser = false, text = out))
                            return
                        }
                        RoutedCommand.Chat -> Unit
                    }

                    busy = true
                    scope.launch {
                        val nativeLibDir = applicationInfo.nativeLibraryDir
                        Log.i(GenieXInferenceEngine.NPU_TAG, "Native lib dir: $nativeLibDir")
                        Log.i(GenieXInferenceEngine.NPU_TAG, "Model absolute path: $modelAbsolutePath")
                        // Real NPU inference off the main thread. No CPU/GPU/NIM fallback:
                        // any failure shows the full stack trace in chat and logcat.
                        val result = withContext(Dispatchers.IO) {
                            try {
                                GenieXInferenceEngine.runNpuTurn(nativeLibDir, modelAbsolutePath, cmd)
                            } catch (t: Throwable) {
                                null
                            }
                        }
                        if (result == null) {
                            val trace = GenieXInferenceEngine.lastNpuError ?: "unknown error"
                            messages.add(ChatMessage(fromUser = false, text = "NPU ERROR: $trace"))
                        } else {
                            when (result) {
                                is GenieXInferenceEngine.NpuResult.Chat ->
                                    // Plain conversation: show the model's text answer.
                                    // Never show an empty bubble: say so plainly instead.
                                    messages.add(ChatMessage(
                                        fromUser = false,
                                        text = result.text.ifBlank { "(the model returned no text)" }
                                    ))
                                is GenieXInferenceEngine.NpuResult.Action -> {
                                    // Unreachable in Chat12: the model is never asked for an
                                    // action. Kept so an unexpected action is still run and
                                    // reported honestly rather than silently dropped.
                                    val act = result.action
                                    val msg = when (act) {
                                        is AuraAction.Say -> act.text
                                        is AuraAction.SendSms -> {
                                            if (act.message.isNullOrBlank()) {
                                                Commands.promptForText(act.phoneNumber)
                                            } else {
                                                Commands.execute(this@MainActivity, act)
                                            }
                                        }
                                        else -> Commands.execute(this@MainActivity, act)
                                    }
                                    messages.add(ChatMessage(
                                        fromUser = false,
                                        text = msg.ifBlank { "The action did not report a result." }
                                    ))
                                }
                            }
                        }
                        // Backend + timing line underneath the reply, one small line.
                        GenieXInferenceEngine.lastNpuStats?.let { stats ->
                            messages.add(ChatMessage(fromUser = false, text = stats, isStats = true))
                        }
                        busy = false
                    }
                }

                val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
                    val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                    if (said != null) {
                        input = said
                        submit()
                    }
                }

                Surface(color = Color.Black) {
                    if (showSettings) {
                        BackHandler { showSettings = false }
                        NvidiaSettingsScreen(onBack = { showSettings = false })
                    } else {
                        val mood = if (busy) AuraMood.THINKING
                            else if (focused) AuraMood.LISTENING
                            else AuraMood.IDLE
                        AuraHomeScreen(
                            mood = mood,
                            input = input,
                            onInputChange = { input = it },
                            onSubmit = { submit() },
                            onFocusChange = { focused = it },
                            onMic = {
                                try {
                                    mic.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                                } catch (e: Exception) {
                                    status = "No speech service: ${e.message}"
                                }
                            },
                            status = status,
                            messages = messages,
                            onGearClicked = { showSettings = true }
                        )
                    }
                }
            }
        }
    }

    /** Handles "open X" on the phone. Returns null if it is not that command. */
        private fun openApp(cmd: String): String? {
            val m = Regex("^(?:open|launch)\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE).find(cmd) ?: return null
            val name = m.groupValues[1].trim()
            val apps = packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            val hit = apps.firstOrNull { it.first.equals(name, true) }
                ?: apps.firstOrNull { it.first.contains(name, true) }
                ?: return "I can't find an app called $name"
            val intent = packageManager.getLaunchIntentForPackage(hit.second) ?: return "I can't open ${hit.first}"
            startActivity(intent)
            return "Opening ${hit.first}"
        }

    }

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF00E5FF),
            secondary = Color(0xFF8B5CF6),
            background = Color.Black,
            surface = Color.Black,
            onPrimary = Color.Black,
            onBackground = Color.White,
            onSurface = Color.White,
        ),
        content = content
    )
}
