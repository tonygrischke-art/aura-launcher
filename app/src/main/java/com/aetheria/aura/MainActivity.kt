package com.aetheria.aura

import android.content.Intent
import android.os.Bundle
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
import com.aetheria.aura.avatar.NvidiaSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuraPrefs.init(this)
        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                val messages = remember { mutableStateListOf<Pair<Boolean, String>>() }
                val scope = rememberCoroutineScope()

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty() || busy) return
                    input = ""
                    status = null
                    messages.add(true to cmd)
                    val opened = Commands.run(this@MainActivity, cmd)
                    if (opened != null) {
                        messages.add(false to opened)
                        return
                    }
                    busy = true
                    val history = messages.takeLast(10).toList()
                    scope.launch {
                        val reply = withContext(Dispatchers.IO) {
                            NvidiaNimClient.ask(history, AuraPrefs.nimApiKey, AuraPrefs.nimModel)
                        }
                        messages.add(false to reply)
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
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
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
