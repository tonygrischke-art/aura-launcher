package com.aetheria.aura.avatar

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.overlay.FloatingOrbService

/**
 * Floating orb toggle. The orb service starts from MainActivity when both
 * this setting is ON and "Display over other apps" is granted. OFF stops
 * the service. When the permission is missing, tapping the toggle opens the
 * Android permission page for com.aetheria.aura; the orb starts on return.
 */
@Composable
fun FloatingOrbSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var enabled by remember { mutableStateOf(AuraPrefs.orbEnabled) }
    var refresh by remember { mutableStateOf(0) }
    val overlay = remember(refresh) { Settings.canDrawOverlays(ctx) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        refresh++
        if (AuraPrefs.orbEnabled && Settings.canDrawOverlays(ctx)) {
            ctx.startForegroundService(Intent(ctx, FloatingOrbService::class.java))
        }
    }

    fun applyOrbState(on: Boolean) {
        AuraPrefs.orbEnabled = on
        enabled = on
        if (on) {
            if (Settings.canDrawOverlays(ctx)) {
                ctx.startForegroundService(Intent(ctx, FloatingOrbService::class.java))
            } else {
                permissionLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.packageName)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        } else {
            ctx.stopService(Intent(ctx, FloatingOrbService::class.java))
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
                "Floating orb",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x0AFFFFFF))
                .clickable { applyOrbState(!enabled) }
                .padding(horizontal = 18.dp, vertical = 15.dp)
        ) {
            Column(
                Modifier.weight(1f)
            ) {
                Text(
                    text = "Floating orb",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = if (enabled && overlay)
                        "On — showing over other apps"
                    else if (enabled)
                        "Grant “Display over other apps” to show the orb"
                    else
                        "Off",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            Switch(
                checked = enabled,
                onCheckedChange = { applyOrbState(it) }
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
        Text(
            text = "Eve's orb stays visible over any app. It is silent and never leaves your device.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
