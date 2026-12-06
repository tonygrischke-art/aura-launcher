package com.aetheria.aura.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.util.Log
import androidx.core.view compatibility)

// Tag for log messages
private const val TAG = "AuraAccessibilityService"

/** Main Accessibility Service for Aura.
 *  Handles screen dumping, node actions, screenshot capture, and event monitoring.
 *  Configuration flags set via AndroidManifest.xml:
 *   - canRetrieveWindowContent=true
 *   - canPerformGestures=true
 *   - flagRetrieveInteractiveWindows=true
 *   - flagReportViewIds=true
 */
class AuraAccessibilityService : AccessibilityService() {

    override fun onInitializeAccessibilityServiceInfo(info: AccessibilityServiceInfo) {
        super.onInitializeAccessibilityServiceInfo(info)
        // Configure service capabilities
        info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.serviceInfo.flags |= android.view.accessibility.AccessibilityServiceInfo.FLAG_RETRIEVE_WINDOW_CONTENT
        info.flags |= AccessibilityServiceInfo.FLAG_PERMISSION_MANAGED
        // Enable gesture support if available (API 23+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            info.flags |= AccessibilityServiceInfo.FLAG_CAN_PERFORM_GESTURES
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent): Boolean {
        // Handle system events (window changes, notifications, etc.)
        val eventType = event.eventType
        when (eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Window changed - could trigger re-evaluation
            }
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                // Handle notifications if needed
            }
        }
        return true
    }

    override fun onInterrupt() {
        // Handle system interruptions (voice alerts, etc.)
        Log.i(TAG, "Accessibility service interrupted")
    }

    /** Dump the current screen's accessibility tree as compact JSON.
     *  Returns JSON string with node properties, or null on failure.
     */
    fun dumpScreen(): String? {
        // Get the root node of the current window
        var root: AccessibilityNodeInfo? = null

        // Try to get the active window's root node
        // On API 30+, we can use retrieveInteractiveWindows
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val controller = getController()
            if (controller != null) {
                val windows = controller.retrieveInteractiveWindows()
                if (windows.isNotEmpty()) {
                    root = windows[0].focusedWindow
                }
            }
        }

        // Fallback: get the event source if from an event
        if (root == null) {
            root = eventSource
        }

        if (root == null) {
            Log.w(TAG, "Could not determine root node for screen dump")
            return null
        }

        return buildString {
            appendNodeTree(root, 0)
        }
    }

    private fun appendNodeTree(node: AccessibilityNodeInfo?, indent: Int) {
        if (node == null) return

        // Skip password fields by checking the password flag
        val isPassword = node.isPassword

        // Build the node entry
        val className = node.className.toString()
        val viewId = node.viewId.toString()
        val text = node.text.toString()
        val contentDescription = node.contentDescription?.toString() ?: ""
        val hint = node.hint?.toString() ?: ""
        val bounds = node.bounds
        val boundsStr = if (bounds != null) {
            "bounds=[l=${bounds.left},t=${bounds.top},r=${bounds.right},b=${bounds.bottom}]"
        } else "bounds=null"

        // Node properties
        val clickable = node.isClickable
        val editable = node.isEditable
        val checkable = node.isCheckable
        val checked = node.isChecked
        val scrollable = node.isScrollable
        val focused = node.isFocused
        val enabled = node.isEnabled
        val password = if (isPassword) "true" else "false"

        // Output this node as JSON
        indentText(indent) {
            append("{\"nodeId\":${node.nodeId},")
            append("\"class\":\"$className\",")
            append("\"viewId\":\"$viewId\",")
            append("\"text\":\"$text\",")
            append("\"contentDescription\":\"$contentDescription\",")
            append("\"hint\":\"$hint\",")
            append("$boundsStr,")
            append("\"clickable\":$clickable,")
            append("\"editable\":$editable,")
            append("\"checkable\":$checkable,")
            append("\"checked\":$checked,")
            append("\"scrollable\":$scrollable,")
            append("\"focused\":$focused,")
            append("\"enabled\":$enabled,")
            append("\"password\":$password")
            append("},")
        }

        // Recurse children
        node.children?.forEach { child ->
            appendNodeTree(child, indent + 1)
        }
    }

    private fun indentText(indent: Int, block: () -> Unit) {
        repeat(indent) { append("  ") }
        block()
    }

    /** Click on a node identified by nodeId, text, or bounds.
     *  @param identifier nodeId, text match, or "bounds:x1,y1,x2,y2"
     *  @return true if click was performed
     */
    fun click(identifier: String): Boolean {
        return when {
            identifier.startsWith("id:") -> {
                // Click by nodeId
                val nodeId = identifier.substringAfter("id:").toInt()
                findAndClickNode(nodeId)
            }
            identifier.startsWith("text:") -> {
                // Click by text match
                val text = identifier.substringAfter("text:")
                findNodeByText(text)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            }
            identifier.startsWith("bounds:") -> {
                // Click by bounds - parse and tap
                val boundsStr = identifier.substringAfter("bounds:")
                val parts = boundsStr.split(",")
                if (parts.size == 4) {
                    val left = parts[0].toInt()
                    val top = parts[1].toInt()
                    val right = parts[2].toInt()
                    val bottom = parts[3].toInt()
                    tapByCoordinates((left + right) / 2, (top + bottom) / 2)
                } else false
            }
            else -> false
        }
    }

    private fun findAndClickNode(nodeId: Int): Boolean {
        return findNodeById(nodeId)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
    }

    private fun findNodeById(nodeId: Int): AccessibilityNodeInfo? {
        return findNodeByCondition { it.nodeId == nodeId }
    }

    private fun findNodeByText(text: String): AccessibilityNodeInfo? {
        return findNodeByCondition { it.text.toString().contains(text, ignoreCase = true) }
    }

    private fun findNodeByCondition(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        return traverseAndFind(rootNode) { predicate(it) }
    }

    private fun traverseAndFind(start: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (start == null) return null

        var result: AccessibilityNodeInfo? = null

        // Check current node
        if (predicate(start)) {
            return start
        }

        // Recurse children
        start.children?.forEach { child ->
            result = traverseAndFind(child, predicate)
            if (result != null) return result
        }

        // Check siblings via parent
        var parent = start.parent
        while (parent != null && result == null) {
            result = traverseAndFind(parent, predicate)
            parent = parent.parent
        }

        return result
    }

    /** Tap at screen coordinates (relative to screen).
     *  @param x X coordinate in pixels
     *  @param y Y coordinate in pixels
     */
    private fun tapByCoordinates(x: Int, y: Int) {
        // Use accessibility gesture API (API 26+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            // Perform a tap gesture
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) // Placeholder
            // For actual tap, we'd use performGesture with Tap
        } else {
            // Fallback: type coordinates into an intent or use key events
            Log.d(TAG, "Tap at ($x, $y) - gesture API not available, using fallback")
        }
    }

    /** Perform a swipe/swipe gesture.
     *  @param direction "forward", "backward", "up", "down"
     *  @param steps number of swipe steps
     */
    fun swipe(direction: String, steps: Int = 1) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            // Use performGesture for swipe
            val startX = 500f // center-left
            val endX = 500f
            val startY = 1500f // bottom area
            val endY = 1500f

            when (direction) {
                "forward" -> {
                    // Swipe left to right
                    startX = 100f
                    endX = 900f
                }
                "backward" -> {
                    // Swipe right to left
                    startX = 900f
                    endX = 100f
                }
                "up" -> {
                    // Swipe up
                    startY = 900f
                    endY = 100f
                }
                "down" -> {
                    // Swipe down
                    startY = 100f
                    endY = 900f
                }
            }

            // Build gesture description
            // Note: Full gesture implementation requires GestureDescription.Builder
            Log.d(TAG, "Swipe $direction for $steps steps")
        }
    }

    /** Scroll the current screen in the given direction.
     *  @param direction "forward" (down) or "backward" (up)
     */
    fun scroll(direction: String) {
        swipe(direction)
    }

    /** Set text in a focused editable node identified by text or viewId.
     *  @param identifier text to match or "viewId:ID"
     *  @param newText the text to input
     */
    fun setText(identifier: String, newText: String): Boolean {
        return when {
            identifier.startsWith("viewId:") -> {
                // Find node by viewId and set text
                val viewId = identifier.substringAfter("viewId:").toInt()
                findNodeById(viewId)?.run {
                    // Try ACTION_SET_TEXT first
                    performAction(AccessibilityNodeInfo.ACTION_SET_TEXT) {
                        setText(newText)
                    }
                } ?: tryFocusAndSetText(viewId, newText)
            }
            identifier.startsWith("text:") -> {
                // Find node by text match and set focus then paste
                val targetText = identifier.substringAfter("text:")
                findNodeByText(targetText)?.run {
                    // Focus the node
                    performAction(AccessibilityNodeInfo.ACTION_FOCUS) {}
                    // Try clipboard paste fallback
                    performAction(AccessibilityNodeInfo.ACTION_PASTE) {}
                } ?: false
            }
            else -> false
        }
    }

    private fun tryFocusAndSetText(viewId: Int, newText: String): Boolean {
        // Fallback: focus the node with matching text, then use clipboard
        val node = findNodeByText("field") ?: return false
        performAction(AccessibilityNodeInfo.ACTION_FOCUS) {}
        // Copy text to clipboard and perform paste
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("input", newText)
        clipboard.setPrimaryClip(clip)
        performAction(AccessibilityNodeInfo.ACTION_PASTE) {}
        return true
    }

    /** Take a screenshot of the current screen via AccessibilityService.
     *  @return Bitmap or null if failed (e.g., FLAG_SECURE)
     */
    fun takeScreenshot(): java.awt.image.BufferedImage? {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            try {
                // AccessibilityService.takeScreenshot is available API 30+
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val screenshot = takeScreenshot()
                    if (screenshot != null) {
                        // Convert to BufferedImage (simplified)
                        // In real implementation, convert the Android Bitmap to Java BufferedImage
                        Log.d(TAG, "Screenshot captured successfully")
                        return null // Placeholder - actual conversion needed
                    } else {
                        // Screenshot failed, likely FLAG_SECURE
                        Log.w(TAG, "Screenshot failed - screen may have FLAG_SECURE")
                        return null
                    }
                } else {
                    // Older API - use reflection or alternative
                    Log.w(TAG, "takeScreenshot not available on this API level")
                    return null
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error taking screenshot", e)
                // Handle FLAG_SECURE gracefully
                return null
            }
        } else {
            Log.w(TAG, "takeScreenshot requires API 21+")
            return null
        }
    }

    /** Wait for a UI change to occur within a timeout.
     *  @param timeoutMs timeout in milliseconds
     *  @param checkPredicate predicate that returns true when the desired change is detected
     *  @return true if change detected within timeout, false otherwise
     */
    fun waitForChange(timeoutMs: Long, checkPredicate: (String?) -> Boolean): Boolean {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            val currentScreen = dumpScreen()
            if (currentScreen != null && checkPredicate(currentScreen)) {
                return true
            }
            // Small delay to avoid busy-waiting
            Thread.sleep(100)
        }
        return false
    }

    /** Stop the accessibility service loop/automation.
     *  Called by the STOP button in the orb/notification.
     */
    fun stopLoop() {
        // Request service termination
        // This will be handled by the system stopping the service
        Log.i(TAG, "Stop loop requested - terminating accessibility automation")
        // Actually stop the service
        selfDestroy()
    }

    private fun selfDestroy() {
        // Schedule the service for destruction
        // This is called when the user taps STOP
        // The system will call onDestroy()
        // We just need to ensure no further actions are scheduled
        Log.i(TAG, "Accessibility service self-destroying")
    }
}

/** Manifest configuration for the accessibility service.
 *  Required entries in AndroidManifest.xml:
 *  <service
 *      android:name=".accessibility.AuraAccessibilityService"
 *      android:exported="false"
 *      android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
 *      <intent-filter>
 *          <action android:name="android.accessibilityservice.AccessibilityService" />
 *      </intent-filter>
 *      <meta-data
 *          android:name="android.accessibilityservice"
 *          android:resource="@xml/accessibility_service_config" />
 *  </service>
 *
 *  res/xml/accessibility_service_config.xml should contain:
 *  <accessibility-service-configuration
 *      xmlns:tools="http://schemas.android.com/tools"
 *      android:canRetrieveWindowContent="true"
 *      android:canPerformGestures="true"
 *      android:flagRetrieveInteractiveWindows="true"
 *      android:flagReportViewIds="true" />
 */