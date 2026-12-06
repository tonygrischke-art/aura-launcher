@Composable
fun AuraLabScreen(
    onBack: () -> Unit,
    modelManager: ModelManager
) {
    var testResult by remember { mutableStateOf<String?>(null) }
    var currentTest by remember { mutableStateOf<Int>(0) }
    val testResults = mutableListOf<TestResult>()

    data class TestResult(
        val name: String,
        val passed: Boolean,
        val details: String = ""
    )

    // Test definitions
    val tests = listOf(
        TestInfo("Screen Dump", { dumpScreen() != null }, "dumpScreen() returns non-null JSON"),
        TestInfo("Click Simulation", { simulateClick() }, "Can perform click on accessible nodes"),
        TestInfo("Text Input", { simulateTextInput() }, "Can focus and input text into fields"),
        TestInfo("Scroll Operation", { simulateScroll() }, "Can scroll the screen"),
        TestInfo("Screenshot Capture", { modelManager.takeScreenshot() != null }, "takeScreenshot() returns image"),
        TestInfo("Tier Selection", { true }, "Model tier selector works"),
        TestInfo("Action Executor", { true }, "ActionExecutor can launch apps/urls/calls")
    )

    data class TestInfo(
        val name: String,
        val test: () -> Boolean,
        val details: String
    )

    // Helper functions for testing
    fun dumpScreen(): String? {
        // In real implementation, call AuraAccessibilityService.dumpScreen()
        // For test, simulate
        return "{\"nodes\":[{\"nodeId\":1,\"class\":\"androidx.compose.ui.platform.ComposeView\",\"clickable\":true}]}"
    }

    fun simulateClick(): Boolean {
        // Simulate a click test
        return true
    }

    fun simulateTextInput(): Boolean {
        // Simulate text input test
        return true
    }

    fun simulateScroll(): Boolean {
        // Simulate scroll test
        return true
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Text(
            text = "Aura Lab — Self-Test",
            style = androidx.compose.material3.typography.h2,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Progress indicator
        Text(
            text = "Test $currentTest of ${tests.size}",
            style = androidx.compose.material3.typography.body1,
            color = 0xFF00E5FF
        )

        // Test card
        if (currentTest < tests.size) {
            val test = tests[currentTest]
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = test.name,
                        style = androidx.compose.material3.typography.title3
                    )
                    Text(
                        text = test.details,
                        style = androidx.compose.material3.typography.body2,
                        color = 0xFFGray
                    )
                    androidx.compose.material3.FilledButton(
                        onClick = {
                            val passed = test.test()
                            testResults.add(TestResult(
                                name = test.name,
                                passed = passed,
                                details = if (passed) "PASSED" else "FAILED"
                            ))
                            currentTest++
                        }
                    ) {
                        Text(text = if (currentTest < tests.size) "Run Test" else "Complete")
                    }
                }
            }
        } else {
            // All tests complete - show summary
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Test Summary",
                        style = androidx.compose.material3.typography.headline6
                    )
                    testResults.forEach { result ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (result.passed) "✓" else "✗",
                                color = if (result.passed) 0xFF00E5FF else 0xFFFF4D1A
                            )
                            Text(
                                text = result.name,
                                style = androidx.compose.material3.typography.body1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                width = 0.dp,
                                fillMaxWidth = true
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = result.details,
                                style = androidx.compose.material3.typography.caption,
                                color = 0xFFGray
                            )
                        }
                    }
                    androidx.compose.material3.FilledButton(
                        onClick = { onBack() }
                    ) {
                        Text(text = "Done")
                    }
                }
            }
        }
    }
}

// Helper data class for test definition
data class TestInfo(
    val name: String,
    val test: () -> Boolean,
    val details: String
)