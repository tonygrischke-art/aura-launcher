@Composable
fun ModelSettingsScreen(
    onBack: () -> Unit,
    modelManager: ModelManager,
    onTierSelected: (ModelTier) -> Unit,
    onImportModel: () -> Unit,
    onUnload: () -> Unit
) {
    var selectedTier by remember { mutableStateOf(modelManager.getPreferredTier()) }
    val activeModel = modelManager.getActiveModel()

    var importDialogVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Text(
            text = "Model Settings",
            style = androidx.compose.material3.typography.h2,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Active model display
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = 2.dp
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Active Model",
                    style = androidx.compose.material3.typography.h6
                )
                Text(
                    text = "${activeModel.name}",
                    style = androidx.compose.material3.typography.body2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tier: ${activeModel.tier.displayName}  |  backend: llama.cpp (${activeModel.tier.computeUnit})",
                    style = androidx.compose.material3.typography.body1,
                    color = androidx.compose.ui.graphics.Color.Gray
                )
                Text(
                    text = "Size: ${activeModel.sizeDisplay}",
                    style = androidx.compose.material3.typography.body2,
                    color = androidx.compose.ui.graphics.Color.Gray
                )
                if (activeModel.mmprojFile != null) {
                    Text(
                        text = "Multimodal projector: yes (VISION tier)",
                        style = androidx.compose.material3.typography.body2,
                        color = androidx.compose.ui.graphics.Color.Green
                    )
                }
            }
        }

        // Tier selector
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Select Tier",
            style = androidx.compose.material3.typography.subtitle2
        )

        // FAST tier option
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = 1.dp,
            onClick = { onTierSelected(ModelTier.FAST) }
        ) {
            val isSelected = selectedTier == ModelTier.FAST
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                modifier2 = if (isSelected) Modifier.background(0x2000E5FF, 0xFF00E5FF) else Modifier
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp, 24.dp)
                        .background(if (isSelected) 0xFF00E5FF else Color.Transparent,
                            if (isSelected) RoundedCornerShape(4.dp) else RoundedCornerShape(0.dp))
                )
                Column(
                    modifier = Modifier.fillMaxWeight().padding(8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Fast",
                        style = androidx.compose.material3.typography.title3,
                        color = if (isSelected) Color.Black else androidx.compose.ui.graphics.Color.Gray
                    )
                    Text(
                        text = "~100-500M abliterated, instant intent parsing",
                        style = androidx.compose.material3.typography.body2,
                        color = androidx.compose.ui.graphics.Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = androidx.compose.material.icons.Favorite.TRUE,
                    contentDescription = "Selected",
                    tint = if (isSelected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.Gray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // SMART tier option
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = 1.dp,
            onClick = { onTierSelected(ModelTier.SMART) }
        ) {
            val isSelected = selectedTier == ModelTier.SMART
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                modifier2 = if (isSelected) Modifier.background(0x208B5CF6, 0xFF8B5CF6) else Modifier
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp, 24.dp)
                        .background(if (isSelected) 0x8B5CF6 else Color.Transparent,
                            if (isSelected) RoundedCornerShape(4.dp) else RoundedCornerShape(0.dp))
                )
                Column(
                    modifier = Modifier.fillMaxWeight().padding(8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Smart",
                        style = androidx.compose.material3.typography.title3,
                        color = if (isSelected) Color.Black else androidx.compose.ui.graphics.Color.Gray
                    )
                    Text(
                        text = "~2-4B abliterated, planning & reasoning",
                        style = androidx.compose.material3.typography.body2,
                        color = androidx.compose.ui.graphics.Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = androidx.compose.material.icons.Favorite.TRUE,
                    contentDescription = "Selected",
                    tint = if (isSelected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.Gray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // VISION tier option
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = 1.dp,
            onClick = { onTierSelected(ModelTier.VISION) }
        ) {
            val isSelected = selectedTier == ModelTier.VISION
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                modifier2 = if (isSelected) Modifier.background(0x20FFC107, 0xFFFFC107) else Modifier
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp, 24.dp)
                        .background(if (isSelected) 0xFFFFC107 else Color.Transparent,
                            if (isSelected) RoundedCornerShape(4.dp) else RoundedCornerShape(0.dp))
                )
                Column(
                    modifier = Modifier.fillMaxWeight().padding(8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Vision",
                        style = androidx.compose.material3.typography.title3,
                        color = if (isSelected) Color.Black else androidx.compose.ui.graphics.Color.Gray
                    )
                    Text(
                        text = "Qwen3-VL Heretic VLM, mmproj enabled",
                        style = androidx.compose.material3.typography.body2,
                        color = androidx.compose.ui.graphics.Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = androidx.compose.material.icons.Favorite.TRUE,
                    contentDescription = "Selected",
                    tint = if (isSelected) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.Gray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Import model button
        Spacer(modifier = Modifier.height(8.dp))
        androidx.compose.material3.FilledButton(
            onClick = { importDialogVisible = true },
            enabled = true
        ) {
            Text(text = "Import Model...")
        }

        // Unload button (only show if a model is loaded)
        if (!activeModel.isDefault) {
            Spacer(modifier = Modifier.height(4.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = { onUnload() },
                enabled = true
            ) {
                Text(text = "Unload Model")
            }
        }
    }

    // Import dialog
    if (importDialogVisible) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { importDialogVisible = false },
            title = { Text("Import Model") },
            text = { /* empty - using custom content */ }
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.Start
            ) {
                Text(
                    text = "Model files are downloaded to your phone's Downloads folder.\nUse the system file picker to select a .gguf file (and .mmproj for VISION).",
                    style = androidx.compose.material3.typography.body1,
                    color = androidx.compose.ui.graphics.Color.Gray
                )

                // File picker would integrate with Storage Access Framework here
                // For now, show a placeholder
                androidx.compose.material3.TextButton(
                    onClick = { importDialogVisible = false },
                    text = "Cancel"
                )
            }
        }
    }
}