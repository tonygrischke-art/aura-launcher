package com.aetheria.aura.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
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
import com.aetheria.aura.persona.Persona
import com.aetheria.aura.persona.PersonaStyle

/** Persona settings screen: choose Eve's speaking style and optionally set custom text. */
@Composable
fun PersonaSettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var selectedStyle by remember { mutableStateOf(Persona.currentStyle(ctx)) }
    var customText by remember { mutableStateOf(Persona.currentCustomText(ctx)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxSize().height(48.dp),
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
                "Persona & Speaking Style",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))

        Text(
            "Choose how Eve speaks. Changes apply to the next reply.",
            color = Color.White.copy(alpha = 0.35f), fontSize = 12.sp
        )
        Spacer(Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize()
        ) {
            items(Persona.styles) { style ->
                val isSelected = selectedStyle == style.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedStyle = style.id
                            if (style.id == "custom") {
                                // Keep existing custom text
                            } else {
                                customText = ""
                            }
                            Persona.saveStyle(ctx, style.id, if (style.id == "custom") customText else "")
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .background(
                            if (isSelected) Color(0x0AFFFFFF) else Color.Transparent,
                            RoundedCornerShape(16.dp)
                        )
                ) {
                    Column(
                        Modifier.weight(1f).padding(start = 8.dp)
                    ) {
                        Text(
                            text = style.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.85f)
                        )
                        Text(
                            text = style.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                    }
                    if (isSelected) {
                        Text(
                            text = "✓",
                            color = AuraColors.Cyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (selectedStyle == "custom") {
            Spacer(Modifier.height(16.dp))
            Text(
                "Custom persona text:",
                color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp
            )
        }
    }
}
