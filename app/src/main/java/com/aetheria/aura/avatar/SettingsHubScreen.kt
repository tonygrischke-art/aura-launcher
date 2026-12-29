package com.aetheria.aura.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.BuildConfig

/** Settings hub. Today: the GenieX probe (local NPU engine test) and model settings. Later: memory, web search key, autonomy level, voice — same entry pattern. */
@Composable
fun SettingsHubScreen(ctx: android.content.Context, onBack: () -> Unit) {
    var page by remember { mutableStateOf("hub") }

    when (page) {
        "genie" -> GenieProbeScreen(onBack = { page = "hub" })
        "persona" -> PersonaSettingsScreen(ctx = ctx, onBack = { page = "hub" })
        else -> Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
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
                Spacer(Modifier.size(10.dp))
                Text(
                    "Settings",
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    BuildConfig.VERSION_NAME,
                    color = Color.White.copy(alpha = 0.3f), fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            SettingRow(
                title = "Genie Probe (Qwen3-1.7B · NPU)",
                subtitle = "Load the staged QAIRT bundle and ask it one question"
            ) { page = "genie" }
            Spacer(Modifier.height(16.dp))
            SettingRow(
                title = "Persona & Speaking Style",
                subtitle = "Spoken, formal, brief, or custom. Editable in Settings."
            ) { page = "persona" }
            Spacer(Modifier.height(16.dp))
            Text(
                "More settings arrive with their features:\n" +
                    "memory · web search key · autonomy level · voice · models",
                color = Color.White.copy(alpha = 0.35f), fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x0AFFFFFF))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 15.dp)
    ) {
        Text(title, color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
    }
}
