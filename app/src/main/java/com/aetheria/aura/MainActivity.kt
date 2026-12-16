package com.aetheria.aura

import android.content.Intent
import android.os.Bundle
import android.util.Log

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
import com.aetheria.aura.avatar.SettingsHubScreen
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

        // The selected LFM3 Omni model lives in app-private storage, never in the APK.
        val modelAbsolutePath = File(
            filesDir,
            GenieXInferenceEngine.NPU_MODEL_FILE_NAME
        ).absolutePath
        Log.i(GenieXInferenceEngine.NPU_TAG, "Model absolute path: $modelAbsolutePath")

        // A prompt can be handed to the app from the shell for scripted runs
        // (the P4 bake-off): am start -n com.aetheria.aura/.MainActivity --es prompt "hi"
        val startupPrompt = intent?.getStringExtra("prompt")
        
        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                val messages = remember { mutableStateListOf<ChatMessage>() }
                val scope = rememberCoroutineScope()
                var recognizing by remember { mutableStateOf(false) }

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

                    // Simple commands never reach the model. Everything else goes to
                    // LFM3 Omni with manual, validated tool calling enabled.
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
                        // Chat17 keeps only the selected LiteRT-LM model resident.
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
                                    // Manual tool execution uses the same code paths as
                                    // simple commands. Calls and texts always need a tap.
                                    val msg = when (val act = result.action) {
                                        is AuraAction.Say -> act.text
                                        is AuraAction.OpenApp -> Commands.openApp(this@MainActivity, act.target)
                                        is AuraAction.OpenUrl -> Commands.openUrl(this@MainActivity, act.url)
                                        is AuraAction.Call -> Commands.call(this@MainActivity, act.phoneNumber)
                                        is AuraAction.SendSms -> {
                                            if (act.message.isNullOrBlank()) {
                                                Commands.promptForText(act.phoneNumber)
                                            } else {
                                                Commands.sendSms(
                                                    this@MainActivity,
                                                    act.phoneNumber,
                                                    act.message
                                                )
                                            }
                                        }
                                        AuraAction.Unknown -> "I couldn't validate that device action."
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

                // Hands-free voice with NO system dialog: the recognizer runs in-process,
                // the launcher stays on screen, and the orb shows the listening state
                // while the mic is open.
                val voice = remember {
                    VoiceRecognizer(this@MainActivity).also { v ->
                        v.onResult = { said -> input = said; submit() }
                        v.onPartial = { partial -> if (input.isEmpty()) input = partial }
                        v.onError = { msg -> status = msg }
                        v.onListeningChanged = { active -> recognizing = active }
                    }
                }
                val micPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) voice.start() else status = "Microphone permission denied"
                }
                DisposableEffect(Unit) { onDispose { voice.destroy() } }
                val onMicTap: () -> Unit = {
                    if (voice.listening) {
                        voice.stop()
                    } else {
                        val granted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) voice.start()
                        else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }

                // A prompt handed in by the shell (P4 bake-off) is submitted once the
                // first frame is up. It goes through the same submit() path as a
                // typed prompt, so the routing and logging are identical.
                LaunchedEffect(startupPrompt) {
                    val p = startupPrompt?.trim().orEmpty()
                    if (p.isNotEmpty()) {
                        input = p
                        submit()
                    }
                }

                Surface(color = Color.Black) {
                    if (showSettings) {
                        BackHandler { showSettings = false }
                        SettingsHubScreen(onBack = { showSettings = false })
                    } else {
                        val mood = when {
                            recognizing -> AuraMood.LISTENING
                            busy -> AuraMood.THINKING
                            focused -> AuraMood.LISTENING
                            else -> AuraMood.IDLE
                        }
                        AuraHomeScreen(
                            mood = mood,
                            input = input,
                            onInputChange = { input = it },
                            onSubmit = { submit() },
                            onFocusChange = { focused = it },
                            onMic = onMicTap,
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
