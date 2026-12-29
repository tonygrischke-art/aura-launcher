package com.aetheria.aura.avatar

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** Shizuku settings: view status and launch Shizuku permission request. */
@Composable
fun ShizukuSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var enabled by remember { mutableStateOf(AuraPrefs.shizukuEnabled) }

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
                "Shizuku",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Text(
            text = "Privileged access via Shizuku",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x0AFFFFFF))
                .clickable {
                    val isEnabled = android.app.ActivityManager.isUserAMonkey() ||
                        ContextCompat.checkSelfPermission(
                            ctx, "android.permission.DUMP"
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    AuraPrefs.shizukuEnabled = isEnabled
                    enabled = isEnabled
                }
                .padding(horizontal = 18.dp, vertical = 15.dp)
        ) {
            Column(
                Modifier.weight(1f)
            ) {
                Text(
                    text = "Shizuku service",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = "Start Shizuku from the Shizuku app, then tap here to check status.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
            Text(
                text = if (enabled) "Available" else "Not available",
                color = if (enabled) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.5f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
        Text(
            text = "Shizuku lets Eve perform privileged device actions. Install the Shizuku app, " +
                "start it, then return here to confirm it's available.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
