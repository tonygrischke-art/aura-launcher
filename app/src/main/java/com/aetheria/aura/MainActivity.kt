package com.aetheria.aura

import android.os.Bundle
import android.util.Log
import android.content.pm.RoleManager
import androidx.activity.ComponentActivity
import androidx.activity.managed
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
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
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.avatar.AuraMood

class MainActivity : ComponentActivity() {

    private val roleHeld by remember { mutableStateOf(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Request HOME role once per app process
        val roleRequestLauncher = managedRoleRequest(object : ActivityResultContracts.RequestLegacyAppSettings() {
            override fun onActivityResult(result: Int) {
                val rm = getSystemService(RoleManager::class.java)
                roleHeld.value = rm.isRoleHeld(RoleManager.ROLE_HOME)
                Log.i("AuraRole", "roleHeld=${roleHeld.value}")
            }
        })
        if (!roleHeld.value) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(
                    rm.createRequestRoleIntent(RoleManager.ROLE_HOME),
                    roleRequestLauncher
                )
            }
        }

        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var phase by remember { mutableStateOf(AuraMood.IDLE) }
                var status by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()

                val controller = remember(scope) {
                    AgentLoopController.create(applicationContext, scope) { event ->
                        when (event) {
                            is AgentLoopController.LoopEvent.Started -> {
                                phase = AuraMood.THINKING
                                status = "Working on: ${event.command.take(60)}"
                            }
                            is AgentLoopController.LoopEvent.Step -> {
                                phase = AuraMood.ACTING
                                status = "Step ${event.step}/${event.max} - ${event.status}"
                            }
                            is AgentLoopController.LoopEvent.Finished -> {
                                val r = event.result
                                phase = if (r is LoopStepResult.Error) AuraMood.ERROR else AuraMood.IDLE
                                status = when (r) {
                                    is LoopStepResult.Success -> "Done: ${r.description}"
                                    is LoopStepResult.Error -> r.reason
                                    is LoopStepResult.StuckDetected ->
                                        "Stuck for ${r.stepsWithoutChange} steps - escalated tier, replanning"
                                    is LoopStepResult.Aborted -> r.reason
                                }
                            }
                        }
                    }
                }

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty() || controller.isRunning) return
                    input = ""
                    status = null
                    controller.start(cmd)
                }

                val shown = if (phase != AuraMood.IDLE) phase
                else if (focused) AuraMood.LISTENING
                else AuraMood.IDLE
                AuraHomeScreen(shown, input, { input = it }, { submit() }, { focused = it }, { }, status)
            }
        }
    }

    private val backPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            // Launcher: consume back press, do nothing (orb handles navigation)
        }
    }
}
