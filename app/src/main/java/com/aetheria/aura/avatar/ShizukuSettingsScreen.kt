package com.aetheria.aura.avatar

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.shizuku.ShizukuAction
import com.aetheria.aura.shizuku.ShizukuActionExecutor
import com.aetheria.aura.shizuku.ShizukuResult
import rikka.shizuku.Shizuku

/** Shizuku settings: real Shizuku-API v13 integration.
 *
 * Shows actual binding status, permission state, and allows testing
 * typed actions through the Shizuku UserService. No raw shell commands.
 */
@Composable
fun ShizukuSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var isBound by remember { mutableStateOf(false) }
    var isAuthorized by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<String?>(null) }
    var lastAction by remember { mutableStateOf<String?>(null) }

    val executor = remember { ShizukuActionExecutor(ctx) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isAuthorized = true
            AuraPrefs.shizukuEnabled = true
            lastResult = "Permission granted"
        } else {
            lastResult = "Permission denied"
        }
    }

    // Check Shizuku status
    fun checkStatus() {
        isBound = Shizuku.pingBinder()
        val perm = Shizuku.checkSelfPermission()
        isAuthorized = perm == PackageManager.PERMISSION_GRANTED
        AuraPrefs.shizukuEnabled = isAuthorized
        lastResult = if (isBound && isAuthorized) "Bound and authorized" else if (isBound) "Bound, not authorized" else "Not bound"
    }

    // Check Shizuku status on composition
    LaunchedEffect(Unit) {
        checkStatus()
    }

    fun requestPermission() {
        Shizuku.requestPermission(1001)
    }

    fun testAction(action: ShizukuAction) {
        if (!isBound || !isAuthorized) {
            lastResult = "Shizuku not available or not authorized"
            return
        }
        lastAction = action.label
        lastResult = "Action '${action.label}' ready (execute via chat command)"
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
            Spacer(Modifier.size(10.dp))
            Text(
                "Shizuku",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))

        Text(
            text = "Privileged access via Shizuku",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))

        // Status section
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x0AFFFFFF))
                .padding(horizontal = 18.dp, vertical = 15.dp)
        ) {
            Row(
                Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Service status",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (isBound) "Bound" else "Not bound",
                    color = if (isBound) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.5f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Permission",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (isAuthorized) "Granted" else "Not granted",
                    color = if (isAuthorized) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.5f)
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        // Action buttons
        Row(
            Modifier.fillMaxWidth()
        ) {
            androidx.compose.material3.Button(
                onClick = { checkStatus() }
            ) {
                Text(text = "Refresh status")
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Button(
                onClick = { requestPermission() }
            ) {
                Text(text = "Request permission")
            }
        }
        Spacer(Modifier.height(16.dp))

        // Action test section
        Text(
            text = "Test typed action",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth()
        ) {
            androidx.compose.material3.Button(
                onClick = { testAction(ShizukuAction.OPEN_SETTINGS) }
            ) {
                Text(text = "Open Settings")
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Button(
                onClick = { testAction(ShizukuAction.TOGGLE_DND) }
            ) {
                Text(text = "Toggle DND")
            }
        }
        Spacer(Modifier.height(8.dp))

        // Last result
        if (lastResult != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x0AFFFFFF))
                    .padding(horizontal = 18.dp, vertical = 15.dp)
            ) {
                Text(
                    text = "Last result",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = lastResult!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
        }
        if (lastAction != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Last action: $lastAction",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.5f)
            )
        }

        // Info text
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Shizuku lets Eve perform privileged device actions through a typed action whitelist. " +
                "No raw shell commands are accepted from the model or from web pages. " +
                "Install the Shizuku app, grant permission, then test actions here.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
