package com.aetheria.aura.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aetheria.aura.BuildConfig
import com.aetheria.aura.ui.OrbTheme
import com.aetheria.aura.ui.OrbTheme.orbGlow

/**
 * Settings hub. Settings: Genie Probe, Persona, Voice, Memory, Web Search Key,
 * Autonomy Level, Permissions, Shizuku. Each entry has a one-line explanation.
 */

@Composable

fun SettingsHubScreen(ctx: android.content.Context, onBack: () -> Unit, initialPage: String? = null) {

    var page by remember { mutableStateOf(initialPage ?: "hub") }

    LaunchedEffect(initialPage) {

        if (initialPage != null) page = initialPage

    }



    when (page) {

        "genie" -> GenieProbeScreen(onBack = { page = "hub" })

        "persona" -> PersonaSettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "voice" -> VoiceSettingsScreen(ctx = ctx, onBack = { page = "hub" })
        "orb" -> FloatingOrbSettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "memory" -> MemorySettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "websearch" -> WebSearchSettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "autonomy" -> AutonomySettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "permissions" -> PermissionsSettingsScreen(ctx = ctx, onBack = { page = "hub" })

        "shizuku" -> ShizukuSettingsScreen(ctx = ctx, onBack = { page = "hub" })

        else -> Column(

            Modifier

                .fillMaxWidth()

                .background(OrbTheme.Black)

                .statusBarsPadding()

                .padding(horizontal = 20.dp)

                .verticalScroll(rememberScrollState())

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

            SettingRow(

                title = "Voice & Microphone",

                subtitle = "Hands-free voice input. Tap the mic to speak."

            ) { page = "voice" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Floating orb",

                subtitle = "Eve's orb visible over any app. On by default."

            ) { page = "orb" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Memory",

                subtitle = "Facts Eve remembers about you. View, edit, delete."

            ) { page = "memory" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Web Search Key",

                subtitle = "API key for web search lookups. Stored privately."

            ) { page = "websearch" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Autonomy Level",

                subtitle = "Low = ask before every action. High = act on confirmed commands."

            ) { page = "autonomy" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Permissions",

                subtitle = "Microphone, Location, Camera — view and request."

            ) { page = "permissions" }

            Spacer(Modifier.height(16.dp))

            SettingRow(

                title = "Shizuku",

                subtitle = "Privileged access via Shizuku service."

            ) { page = "shizuku" }

            Spacer(Modifier.height(16.dp))

            Text(

                "Model settings are in the Model Settings screen from the home gear.",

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

            .orbGlow(RoundedCornerShape(16.dp), 12.dp)

            .clip(RoundedCornerShape(16.dp))

            .background(OrbTheme.GlassFillSofter)

            .border(1.dp, OrbTheme.GlassBorderSoft, RoundedCornerShape(16.dp))

            .clickable { onClick() }

            .padding(horizontal = 18.dp, vertical = 15.dp)

    ) {

        Text(title, color = Color.White, fontSize = 15.sp)

        Spacer(Modifier.height(3.dp))

        Text(subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)

    }

}

