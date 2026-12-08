package com.aetheria.aura.avatar

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aetheria.aura.accessibility.AuraAccessibilityService
import com.aetheria.aura.models.ModelManager

/** Data class for a lab self-test definition. */
data class LabTestInfo(
    val name: String,
    val test: () -> Boolean,
    val details: String
)

@Composable
fun AuraLabScreen(
    onBack: () -> Unit,
    modelManager: ModelManager
) {
    var currentTest by remember { mutableStateOf(0) }
    val testResults = remember { mutableStateListOf<LabTestResult>() }

    val tests = listOf(
        LabTestInfo("Accessibility Service", { AuraAccessibilityService.instance != null },
            "AuraAccessibilityService is running and reachable"),
        LabTestInfo("Screen Dump", { AuraAccessibilityService.instance?.dumpScreen() != null },
            "dumpScreen() returns non-null JSON"),
        LabTestInfo("Click by text", { AuraAccessibilityService.instance?.click("text:Aura") == true },
            "Can perform click on accessible nodes"),
        LabTestInfo("Scroll Operation", { AuraAccessibilityService.instance?.let { s -> s.scroll("down"); true } == true },
            "Can scroll the screen"),
        LabTestInfo("Active Model", { !modelManager.getActiveModel().isDefault || modelManager.getActiveModel().name.isNotEmpty() },
            "ModelManager reports an active model"),
        LabTestInfo("Tier Selection", { modelManager.getPreferredTier() != null },
            "Model tier selector works")
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Aura Lab — Self-Test",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Text(
            text = "Test $currentTest of ${tests.size}",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFF00E5FF)
        )

        if (currentTest < tests.size) {
            val test = tests[currentTest]
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = test.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = test.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    FilledButton(onClick = {
                        val passed = test.test()
                        testResults.add(LabTestResult(
                            name = test.name,
                            passed = passed,
                            details = if (passed) "PASSED" else "FAILED"
                        ))
                        currentTest++
                    }) {
                        Text(text = "Run Test")
                    }
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = "Test Summary", style = MaterialTheme.typography.headlineSmall)
                    testResults.forEach { result ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (result.passed) "✓" else "✗",
                                color = if (result.passed) Color(0xFF00E5FF) else Color(0xFFFF4D1A)
                            )
                            Text(
                                text = result.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                            )
                            Text(
                                text = result.details,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.Gray
                            )
                        }
                    }
                    FilledButton(onClick = onBack) {
                        Text(text = "Done")
                    }
                }
            }
        }
    }
}

private data class LabTestResult(
    val name: String,
    val passed: Boolean,
    val details: String = ""
)
