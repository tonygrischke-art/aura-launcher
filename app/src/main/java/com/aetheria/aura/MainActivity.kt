package com.aetheria.aura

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.SettingsHubScreen
import com.aetheria.aura.chat.ChatViewModel
import com.aetheria.aura.geniex.GenieXInferenceEngine

class MainActivity : ComponentActivity() {

    /**
     * Shell-prompt channel. singleTask means a repeat `am start` arrives via
     * onNewIntent, NOT onCreate — reading the extra only in onCreate silently
     * drops every later prompt (the "hi"/"share" prompts did nothing).
     */
    /**
     * Shell-prompt channel. singleTask means a repeat `am start` arrives via
     * onNewIntent, NOT onCreate — reading the extra only in onCreate silently
     * drops every later prompt. A QUEUE (not a single value) so rapid prompts
     * don't overwrite each other before the effect drains them.
     */
    private val promptQueue = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val promptTick = mutableStateOf(0)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("prompt")?.let { promptQueue.add(it) }
        promptTick.value++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuraPrefs.init(this)

        // The Qwen3-1.7B GenieX bundle is lazy-loaded by the shared engine on
        // the first chat turn (see ChatViewModel); nothing loads at startup.

        // A prompt can be handed to the app from the shell for scripted runs:
        // am start -n com.aetheria.aura/.MainActivity --es prompt "hi"
        intent?.getStringExtra("prompt")?.let { promptQueue.add(it) }
        promptTick.value++

        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                var recognizing by remember { mutableStateOf(false) }

                val vm: ChatViewModel = viewModel()
                val messages by vm.messages.collectAsStateWithLifecycle()
                val busy by vm.busy.collectAsStateWithLifecycle()
                val screenContext by com.aetheria.aura.ui.ScreenContextState.current
                    .collectAsStateWithLifecycle()

                // "what's here?" — reads the visible screen text in code (no model),
                // via the accessibility dump. Honest failure when the service is off.
                val onScreenContextClick: () -> Unit = {
                    val svc = com.aetheria.aura.accessibility.AuraAccessibilityService.instance
                    if (svc == null) {
                        vm.appendLocal(
                            false,
                            "Turn on Aura's accessibility service in Settings first."
                        )
                    } else {
                        try {
                            val dump = svc.dumpScreen()
                            val arr = org.json.JSONArray(dump ?: "[]")
                            val texts = mutableListOf<String>()
                            for (i in 0 until arr.length()) {
                                val t = arr.getJSONObject(i).optString("text", "")
                                if (t.isNotBlank() && texts.none { it.equals(t, true) }) texts.add(t)
                                if (texts.size >= 12) break
                            }
                            vm.appendLocal(
                                false,
                                if (texts.isEmpty()) "Nothing readable on screen."
                                else "On screen: " + texts.joinToString(" · ")
                            )
                        } catch (e: Exception) {
                            vm.appendLocal(false, "Screen read failed: ${e.message}")
                        }
                    }
                }

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty() || busy) return
                    input = ""
                    status = null

                    // Stage 2: "stop" / "Aura, stop" cancels generation immediately.
                    if (cmd.equals("stop", true) || cmd.equals("aura stop", true) ||
                        cmd.equals("cancel", true)
                    ) {
                        vm.stop()
                        return
                    }

                    // Stage 1: "retry" re-runs the last chat turn on an error.
                    if (cmd.equals("retry", true) && vm.lastChatText != null) {
                        vm.submitChat(vm.lastChatText!!)
                        return
                    }

                    // Chat23: name facts in code, before any routing.
                    val facts = com.aetheria.aura.chat.UserFacts
                    // "who am i" is answered in code from the saved name.
                    if (facts.isWhoAmIQuestion(cmd)) {
                        vm.appendLocal(fromUser = false, text = facts.whoAmI(this@MainActivity))
                        return
                    }
                    // "who are you" — identity from code, never the model.
                    if (facts.isWhoAreYouQuestion(cmd)) {
                        vm.appendLocal(
                            fromUser = false,
                            text = "I'm Aura, your on-device assistant. " +
                                "I run entirely on this phone's NPU."
                        )
                        return
                    }
                    // "my name is X" / "i am X" / "call me X" saves the name.
                    facts.learnUserName(this@MainActivity, cmd)?.let {
                        vm.appendLocal(fromUser = false, text = it)
                        return
                    }
                    // Other personal facts ("my girlfriend is Alisha", aliases).
                    facts.maybeLearnFrom(this@MainActivity, cmd)
                        ?.let { vm.appendLocal(fromUser = false, text = it) }

                    // Chat23 FIX 2: "what tools/skills do you have" is answered
                    // from the code-owned registry, never from the model.
                    if (Regex(
                            "^(?:what|which)\\s+(?:tools?|skills?|abilities|functions|commands)\\b",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(cmd) ||
                        Regex("^what can you do", RegexOption.IGNORE_CASE).containsMatchIn(cmd)
                    ) {
                        vm.appendLocal(
                            fromUser = false,
                            text = com.aetheria.aura.ui.ToolRegistry.answerText(this@MainActivity)
                        )
                        return
                    }

                    // A pending "text Alice" is waiting for the message body: the body is
                    // the message text, not a command, so it is handled locally.
                    if (Commands.hasPendingText()) {
                        val body = Commands.run(this@MainActivity, cmd)
                        if (body != null) {
                            vm.appendLocal(fromUser = false, text = body)
                            return
                        }
                    }

                    // Simple commands never reach the model: CommandRouter parses them
                    // in code and MainActivity runs them. Everything else is chat, and
                    // chat replies never trigger actions.
                    when (val routed = CommandRouter.route(cmd)) {
                        is RoutedCommand.Local -> {
                            val out = CommandRouter.run(this@MainActivity, routed)
                            Log.i(GenieXInferenceEngine.TAG,
                                "local command: ${routed.kind} '${routed.target}' -> $out")
                            vm.appendLocal(fromUser = false, text = out)
                            return
                        }
                        RoutedCommand.Chat -> Unit
                    }

                    vm.submitChat(cmd)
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

                // A prompt handed in by the shell is submitted once the first frame is
                // up. It goes through the same submit() path as a typed prompt, so the
                // routing and logging are identical.
                LaunchedEffect(promptTick.value) {
                    while (true) {
                        val p = promptQueue.poll()?.trim().orEmpty()
                        if (p.isEmpty()) break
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
                            screenContext = screenContext,
                            onScreenContextClick = onScreenContextClick,
                            onStop = { vm.stop() },
                            onGearClicked = { showSettings = true }
                        )
                    }
                }
            }
        }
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