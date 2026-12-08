package com.aetheria.aura.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aetheria.aura.models.ModelManager

private data class OnboardingStepData(
    val title: String,
    val description: String,
    val instructions: String
)

private val onboardingSteps = listOf(
    OnboardingStepData(
        "Set as Default Launcher",
        "Make Aura your default home launcher.\nThis allows Aura to intercept the HOME intent and provide hands-free operation.",
        "1. Open Android Settings → Apps → Default Apps → Home\n2. Select \"Aura\"\n3. Confirm the switch"
    ),
    OnboardingStepData(
        "Enable Accessibility Service",
        "Allow Aura to observe and interact with on-screen elements.\nRequired for the floating orb and tap-anywhere functionality.",
        "1. Open Settings → Accessibility → Aura\n2. Toggle \"Use Aura Accessibility Service\" ON\n3. Grant permissions when prompted"
    ),
    OnboardingStepData(
        "Enable Notification Listener",
        "Allow Aura to read notifications for 2FA codes and status updates.\nRequired for SMS-based 2FA and app notifications.",
        "1. Open Settings → Notifications → Notification history\n2. Toggle \"Aura\" ON\n3. Grant permission to read all notifications"
    ),
    OnboardingStepData(
        "Display Over Other Apps (Floating Orb)",
        "Allow Aura to draw the interactive orb over other apps.\nRequired for the always-on wake word and STOP button.",
        "1. Open Settings → Apps → Aura → Special access → Display over other apps\n2. Toggle ON\n3. Confirm the permission request"
    ),
    OnboardingStepData(
        "Contacts & SMS Permissions",
        "Allow Aura to read contacts for call/SMS resolution.\nRequired for make call and send text actions.",
        "1. Open Settings → Apps → Aura → Permissions\n2. Grant \"Read Contacts\" and \"Send SMS\"\n3. Accept the permission dialogs"
    ),
    OnboardingStepData(
        "Battery Optimization Exemption",
        "Prevent Aura from being optimised when running in background.\nRequired for wake word service to stay active.",
        "1. Open Settings → Battery → Battery optimization\n2. Select \"Aura\" → Don't optimise\n3. Confirm the selection"
    )
)

@Composable
fun OnboardingScreen(
    onContinue: () -> Unit,
    onSkip: () -> Unit,
    modelManager: ModelManager
) {
    var step by remember { mutableStateOf(1) }
    val totalSteps = onboardingSteps.size + 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start
    ) {
        // Step indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(totalSteps) { i ->
                val isCurrent = i + 1 == step
                val isCompleted = i < step - 1
                val color = if (isCurrent) Color(0xFF00E5FF)
                    else if (isCompleted) Color(0xFF8B5CF6)
                    else Color.Gray
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(color, RoundedCornerShape(4.dp))
                )
                if (i < totalSteps - 1) {
                    Spacer(modifier = Modifier.width(8.dp))
                }
            }
        }

        if (step <= onboardingSteps.size) {
            val data = onboardingSteps[step - 1]
            OnboardingStepCard(
                step = step,
                totalSteps = totalSteps,
                data = data,
                buttonLabel = if (step == onboardingSteps.size) "Continue" else "Next",
                onButton = { step++ }
            )
        } else {
            // Final step: all set
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "All set! Aura is ready for hands-free use.",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Say \"Hey Aura\" followed by a command to get started.",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(12.dp))
                FilledButton(onClick = {
                    onContinue()
                    onSkip()
                }) {
                    Text(text = "Finish & Start Aura")
                }
            }
        }

        TextButton(onClick = onSkip) {
            Text("Skip setup")
        }
    }
}

@Composable
private fun OnboardingStepCard(
    step: Int,
    totalSteps: Int,
    data: OnboardingStepData,
    buttonLabel: String,
    onButton: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Step $step/$totalSteps",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF00E5FF)
            )
            Text(
                text = data.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = data.description,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
            Text(
                text = data.instructions,
                style = MaterialTheme.typography.labelSmall,
                color = Color.Gray
            )
            FilledButton(onClick = onButton) {
                Text(text = buttonLabel)
            }
        }
    }
}
