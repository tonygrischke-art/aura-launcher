@Composable
fun OnboardingScreen(
    onContinue: () -> Unit,
    onSkip: () -> Unit,
    modelManager: ModelManager
) {
    var step by remember { mutableStateOf(1) }
    val totalSteps = 7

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
                val isCompleted = i < step
                val color = if (isCurrent) 0xFF00E5FF else if (isCompleted) 0xFF8B5CF6 else 0xFFGray
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(color, if (isCurrent || isCompleted) RoundedCornerShape(4.dp) else RoundedCornerShape(0.dp))
                )
                if (i < totalSteps - 1) {
                    Spacer(modifier = Modifier.width(8.dp))
                }
            }
        }

        // Step content
        when (step) {
            1 -> onboardingStep1(onboardingStep2)
            2 -> onboardingStep2(onboardingStep3)
            3 -> onboardingStep3(onboardingStep4)
            4 -> onboardingStep4(onboardingStep5)
            5 -> onboardingStep5(onboardingStep6)
            6 -> onboardingStep6(onboardingStep7)
            7 -> onboardingStep7(onFinish)
        }
    }

    // Individual step composables
    fun onboardingStep1(next: (() -> Unit)) {
        cardStep("Set as Default Launcher",
            "Make Aura your default home launcher.\nThis allows Aura to intercept the HOME intent and provide hands-free operation.",
            "1. Open Android Settings → Apps → Default Apps → Home\n2. Select \"Aura\"\n3. Confirm the switch",
            next)
    }

    fun onboardingStep2(next: (() -> Unit)) {
        cardStep("Enable Accessibility Service",
            "Allow Aura to observe and interact with on-screen elements.\nRequired for the floating orb and tap-anywhere functionality.",
            "1. Open Settings → Accessibility → Aura\n2. Toggle \"Use Aura Accessibility Service\" ON\n3. Grant permissions when prompted",
            next)
    }

    fun onboardingStep3(next: (() -> Unit)) {
        cardStep("Enable Notification Listener",
            "Allow Aura to read notifications for 2FA codes and status updates.\nRequired for SMS-based 2FA and app notifications.",
            "1. Open Settings → Notifications → Notification history\n2. Toggle \"Aura\" ON\n3. Grant permission to read all notifications",
            next)
    }

    fun onboardingStep4(next: (() -> Unit)) {
        cardStep("Display Over Other Apps (Floating Orb)",
            "Allow Aura to draw the interactive orb over other apps.\nRequired for the always-on wake word and STOP button.",
            "1. Open Settings → Apps → Aura → Special access → Display over other apps\n2. Toggle ON\n3. Confirm the permission request",
            next)
    }

    fun onboardingStep5(next: (() -> Unit)) {
        cardStep("Contacts & SMS Permissions",
            "Allow Aura to read contacts for call/SMS resolution.\nRequired for make call and send text actions.",
            "1. Open Settings → Apps → Aura → Permissions\n2. Grant \"Read Contacts\" and \"Send SMS\"\n3. Accept the permission dialogs",
            next)
    }

    fun onboardingStep6(next: (() -> Unit)) {
        cardStep("Battery Optimization Exemption",
            "Prevent Aura from being optimised when running in background.\nRequired for wake word service to stay active.",
            "1. Open Settings → Battery → Battery optimization\n2. Select \"Aura\" → Don't optimise\n3. Confirm the selection",
            next)
    }

    fun onboardingStep7(onFinish: () -> Unit) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Center
        ) {
            Text(
                text = "All set! Aura is ready for hands-free use.",
                style = androidx.compose.material3.typography.headline6,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Say \"Hey Aura\" followed by a command to get started.",
                style = androidx.compose.material3.typography.body1,
                textAlign = TextAlign.Center,
                color = androidx.compose.ui.graphics.Color.Gray
            )
            Spacer(modifier = Modifier.height(24.dp))
            androidx.compose.material3.FilledButton(
                onClick = {
                    // Verify all permissions are granted
                    // In a real implementation, check each permission
                    onFinish()
                }
            ) {
                Text(text = "Finish & Start Aura")
            }
        }
    }

    // Common card component
    fun cardStep(title: String, description: String, instructions: String, next: () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = 2.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Step $step/$totalSteps",
                        style = androidx.compose.material3.typography overline,
                        color = 0xFF00E5FF
                    )
                    Text(
                        text = title,
                        style = androidx.compose.material3.typography.h6,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = description,
                    style = androidx.compose.material3.typography.body2,
                    color = androidx.compose.ui.graphics.Color.Gray,
                    maxLines = 2,
                    overflow = TextOverflow.Truncate
                )
                Text(
                    text = "Instructions: $instructions",
                    style = androidx.compose.material3.typography.caption,
                    color = androidx.compose.ui.graphics.Color.SlateGray
                )
            }
        }
    }
}