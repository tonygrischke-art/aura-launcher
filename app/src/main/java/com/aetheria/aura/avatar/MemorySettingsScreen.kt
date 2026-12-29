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
import com.aetheria.aura.chat.UserFacts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue

/** Memory settings: view, edit, and delete facts Eve remembers about you. */
@Composable
fun MemorySettingsScreen(
    ctx: android.content.Context,
    onBack: () -> Unit
) {
    var facts by remember { mutableStateOf(UserFacts.allFacts(ctx)) }
    var editKey by remember { mutableStateOf<String?>(null) }
    var editValue by remember { mutableStateOf("") }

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
                "Memory",
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        Text(
            text = "Facts Eve remembers about you",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))

        if (facts.isEmpty()) {
            Text(
                text = "No facts saved yet. Eve learns when you say \"remember that...\" or answers \"I don't know yet. What's...?\"",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x0AFFFFFF))
            ) {
                facts.entries.forEach { (key, value) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .clickable {
                                editKey = key
                                editValue = value
                            }
                    ) {
                        Column(
                            Modifier.weight(1f)
                        ) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = value.take(60) + if (value.length > 60) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f),
                                maxLines = 1
                            )
                        }
                        Text(
                            text = "✎",
                            color = Color(0xFF00E5FF),
                            fontSize = 20.sp
                        )
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
                }
            }
        }

        editKey?.let { key ->
            androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
            Text(
                text = "Edit \"$key\"",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            androidx.compose.material3.TextField(
                value = editValue,
                onValueChange = { editValue = it },
                label = { Text(text = "Value") },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp)
            ) {
                androidx.compose.material3.Button(
                    onClick = {
                        UserFacts.rememberFact(ctx, key, editValue)
                        facts = UserFacts.allFacts(ctx)
                        editKey = null
                        editValue = ""
                    }
                ) {
                    Text(text = "Save")
                }
                androidx.compose.material3.TextButton(
                    onClick = {
                        UserFacts.forgetFact(ctx, key)
                        facts = UserFacts.allFacts(ctx)
                        editKey = null
                        editValue = ""
                    }
                ) {
                    Text(text = "Delete")
                }
                androidx.compose.material3.TextButton(
                    onClick = { editKey = null; editValue = "" }
                ) {
                    Text(text = "Cancel")
                }
            }
        }
    }
}
