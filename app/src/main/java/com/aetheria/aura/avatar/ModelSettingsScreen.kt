package com.aetheria.aura.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.models.ModelManager
import com.aetheria.aura.models.ModelTier

private val AuraCyan = Color(0xFF00E5FF)
private val AuraViolet = Color(0xFF8B5CF6)
private val AuraAmber = Color(0xFFFFC107)

@Composable
fun ModelSettingsScreen(
    onBack: () -> Unit,
    modelManager: ModelManager,
    onTierSelected: (ModelTier) -> Unit,
    onImportModel: () -> Unit,
    onUnload: () -> Unit
) {
    var selectedTier by remember { mutableStateOf(modelManager.getPreferredTier()) }
    var apiKey by remember { mutableStateOf(AuraPrefs.nimApiKey) }
    var model by remember { mutableStateOf(AuraPrefs.nimModel) }

    val activeModel = modelManager.getActiveModel()
    var importDialogVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Model Settings",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Back button
        OutlinedButton(onClick = onBack) {
            Text("Back")
        }

        // Active model display
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = "Active Model", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = activeModel.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tier: ${activeModel.tier.displayName}  |  backend: llama.cpp (${activeModel.tier.computeUnit})",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Gray
                )
                Text(
                    text = "Size: ${activeModel.sizeDisplay}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                if (activeModel.mmprojFile != null) {
                    Text(
                        text = "Multimodal projector: yes (VISION tier)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Green
                    )
                }
            }
        }

        Text(text = "Select Tier", style = MaterialTheme.typography.titleMedium)

        TierOptionCard(
            title = "Fast",
            description = "~100-500M abliterated, instant intent parsing",
            accent = AuraCyan,
            isSelected = selectedTier == ModelTier.FAST
        ) { onTierSelected(ModelTier.FAST) }

        TierOptionCard(
            title = "Smart",
            description = "~2-4B abliterated, planning & reasoning",
            accent = AuraViolet,
            isSelected = selectedTier == ModelTier.SMART
        ) { onTierSelected(ModelTier.SMART) }

        TierOptionCard(
            title = "Vision",
            description = "Qwen3-VL Heretic VLM, mmproj enabled",
            accent = AuraAmber,
            isSelected = selectedTier == ModelTier.VISION
        ) { onTierSelected(ModelTier.VISION) }

        // NVIDIA NIM settings
        OutlinedTextField(
            value = apiKey,
            modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            onValueChange = { apiKey = it },
            label = { Text("NVIDIA API key") }
        )
        OutlinedTextField(
            value = model,
            modifier = Modifier.fillMaxWidth(),
            onValueChange = { model = it },
            label = { Text("NIM model") }
        )
        Button(onClick = {
            AuraPrefs.nimApiKey = apiKey
            AuraPrefs.nimModel = model
        }) {
            Text(text = "Save")
        }

        Button(onClick = {
            importDialogVisible = true
            onImportModel()
        }) {
            Text(text = "Import Model...")
        }

        if (!activeModel.isDefault) {
            OutlinedButton(onClick = onUnload) {
                Text(text = "Unload Model")
            }
        }
    }

    if (importDialogVisible) {
        AlertDialog(
            onDismissRequest = { importDialogVisible = false },
            title = { Text("Import Model") },
            text = {
                Text(
                    text = "Model files are downloaded to your phone's Downloads folder.\n" +
                        "Use the system file picker to select a .gguf file (and .mmproj for VISION).",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Gray
                )
            },
            confirmButton = {
                TextButton(onClick = { importDialogVisible = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TierOptionCard(
    title: String,
    description: String,
    accent: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isSelected) accent.copy(alpha = 0.13f) else Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(
                        if (isSelected) AuraCyan else Color.Transparent,
                        RoundedCornerShape(4.dp)
                    )
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isSelected) Color.Black else Color.DarkGray
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
            if (isSelected) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "✓",
                    color = if (isSelected) Color.Black else Color.Gray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}