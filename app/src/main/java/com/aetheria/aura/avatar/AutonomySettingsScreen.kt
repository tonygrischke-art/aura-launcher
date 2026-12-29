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
import androidx.compose.material3.RadioButton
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

/** Autonomy settings: how much Eve can act on her own. */
@Composable
fun AutonomySettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var level by remember { mutableStateOf(AuraPrefs.autonomyLevel) }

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
                "Autonomy Level",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Text(
            text = "How much Eve can act without asking",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x0AFFFFFF))
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .clickable {
                        level = "low"
                        AuraPrefs.autonomyLevel = "low"
                    }
            ) {
                RadioButton(
                    selected = level == "low",
                    onClick = { level = "low"; AuraPrefs.autonomyLevel = "low" }
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = "Low — ask before every action",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = "Eve asks you to confirm before calling, texting, or changing settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .clickable {
                        level = "high"
                        AuraPrefs.autonomyLevel = "high"
                    }
            ) {
                RadioButton(
                    selected = level == "high",
                    onClick = { level = "high"; AuraPrefs.autonomyLevel = "high" }
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = "High — act on confirmed commands only",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = "Eve runs device commands you've already approved without re-asking.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
        Text(
            text = "Changing autonomy requires your tap to confirm — Eve never changes it by chat alone.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}
