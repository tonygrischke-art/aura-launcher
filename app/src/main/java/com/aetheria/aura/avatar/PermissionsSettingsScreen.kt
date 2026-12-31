package com.aetheria.aura.avatar

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.ui.OrbTheme
import com.aetheria.aura.ui.OrbTheme.orbGlow
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip

/** Permissions settings: view status and open the Android settings page for each. */
@Composable
fun PermissionsSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    // Toggled when the user returns from a settings page, forcing a recompose
    // so the Granted / Not granted badge refreshes.
    var refresh by remember { mutableStateOf(0) }

    val recordAudio = remember(refresh) {
        ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val fineLocation = remember(refresh) {
        ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val camera = remember(refresh) {
        ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val overlay = remember(refresh) { Settings.canDrawOverlays(ctx) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ -> refresh++ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OrbTheme.Black)
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "←",
                color = OrbTheme.Cyan,
                fontSize = 22.sp,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onBack() }
                    .padding(6.dp)
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            Text(
                "Permissions",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Text(
            text = "App permissions Eve needs",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        permRow(
            title = "Microphone",
            subtitle = "Voice input — Eve listens when you tap the mic",
            granted = recordAudio,
            onRequest = {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", ctx.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            ctx = ctx
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
        permRow(
            title = "Location",
            subtitle = "Weather answers — Eve checks current conditions",
            granted = fineLocation,
            onRequest = {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", ctx.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            ctx = ctx
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
        permRow(
            title = "Camera",
            subtitle = "Vision — Eve can see what's on screen or through the camera",
            granted = camera,
            onRequest = {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", ctx.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            ctx = ctx
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
        permRow(
            title = "Display over other apps",
            subtitle = "Floating mic overlay — Eve's mic button over any app",
            granted = overlay,
            onRequest = {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.packageName)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            ctx = ctx
        )
    }
}

@Composable
private fun permRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit,
    ctx: android.content.Context
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .orbGlow(RoundedCornerShape(16.dp), 12.dp)
            .background(OrbTheme.GlassFillSofter)
            .border(1.dp, OrbTheme.GlassBorderSoft, RoundedCornerShape(16.dp))
            .clickable { onRequest() }
            .padding(horizontal = 18.dp, vertical = 15.dp)
    ) {
        Column(
            Modifier.weight(1f)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f)
            )
        }
        Text(
            text = if (granted) "Granted" else "Not granted",
            color = if (granted) OrbTheme.CyanDeep else Color.White.copy(alpha = 0.5f)
        )
    }
}
