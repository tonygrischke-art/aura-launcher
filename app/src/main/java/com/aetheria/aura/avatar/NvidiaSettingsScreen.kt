package com.aetheria.aura.avatar

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aetheria.aura.AuraPrefs
import com.aetheria.aura.NvidiaNimClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun NvidiaSettingsScreen(onBack: () -> Unit) {
    var apiKey by remember { mutableStateOf(AuraPrefs.nimApiKey) }
    var model by remember { mutableStateOf(AuraPrefs.nimModel) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun save() {
        AuraPrefs.nimApiKey = apiKey.trim()
        AuraPrefs.nimModel = model.trim()
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("NVIDIA NIM Settings", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(),
            label = { Text("NVIDIA API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(),
            label = { Text("Model") }, singleLine = true)
        Button(onClick = { save(); result = "Saved" }) { Text("Save") }
        Button(onClick = {
            save()
            result = "Testing..."
            scope.launch {
                result = withContext(Dispatchers.IO) {
                    NvidiaNimClient.ask(listOf(true to "Say hello"), apiKey, model)
                }
            }
        }) { Text("Test") }
        OutlinedButton(onClick = onBack) { Text("Back") }
        Text(result)
    }
}
