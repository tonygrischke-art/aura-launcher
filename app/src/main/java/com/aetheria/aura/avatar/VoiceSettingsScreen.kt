package com.aetheria.aura.avatar

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.R
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.core.content.ContextCompat

/** Voice settings: toggle microphone input on/off. */
@Composable
fun VoiceSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var voiceEnabled by remember { mutableStateOf(AuraPrefs.voiceEnabled) }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AuraPrefs.voiceEnabled = true
            voiceEnabled = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "←",
                color = AuraColors.Cyan,
                fontSize = 22.sp,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onBack() }
                    .padding(6.dp)
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            Text(
                "Voice & Microphone",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x0AFFFFFF))
                .clickable {
                    if (ContextCompat.checkSelfPermission(
                            ctx, Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        voiceEnabled = !voiceEnabled
                        AuraPrefs.voiceEnabled = voiceEnabled
                    } else {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                .padding(horizontal = 18.dp, vertical = 15.dp)
        ) {
            Text(
                text = "Microphone input",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            Text(
                text = if (voiceEnabled) "On" else "Off",
                color = if (voiceEnabled) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.5f)
            )
            Switch(
                checked = voiceEnabled,
                onCheckedChange = {
                    if (ContextCompat.checkSelfPermission(
                            ctx, Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        voiceEnabled = it
                        AuraPrefs.voiceEnabled = it
                    } else {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
        Text(
            text = "Hands-free voice input. Tap the mic in chat to speak; Eve listens and replies." +
                " Microphone permission is required to use voice.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
