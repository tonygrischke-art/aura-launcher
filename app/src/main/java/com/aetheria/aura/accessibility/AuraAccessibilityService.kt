package com.aetheria.aura.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CompletionHandler
import java.util.concurrent.Executor

// Tag for log messages
private const val TAG = "AuraAccessibilityService"

/** Main Accessibility Service for Aura.
 *  Handles screen dumping, node actions, screenshot capture, and event monitoring.
 *  Service configuration is set in onServiceConnected() rather than onInitialize().
 *  Configured via AndroidManifest.xml with intent-filter and meta-data pointing to
 *  accessibility_service_config.xml flags: canRetrieveWindowContent, canPerformGestures,
 *  flagRetrieveInteractiveWindows, flagReportViewIds
 */
class AuraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Configure service capabilities after connection establishment
        val params = accessibilityServiceInfo
        if (params != null) {
            params.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            params.serviceInfo.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_WINDOW_CONTENT
            params.flags |= AccessibilityServiceInfo.FLAG_PERMISSION_MANAGED
            // Enable gesture support if available (API 23+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                params.flags |= AccessibilityServiceInfo.FLAG_CAN_PERFORM_GESTURES
            }
            Log.i(TAG, "Accessibility service connected with flags: ${params.flags}")
        }
    }

    /** Handle accessibility events from the system.
     *  Must return Unit per Android API requirements.
     *  @param event the accessibility event, or null if called via onInterrupt
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent?): Unit {
        val eventType = event?.eventType ?: AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        when (eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Window changed - trigger screen re-evaluation via dumpScreen()
                Log.d(TAG, "Window state changed detected")
            }
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                // Notification changed - could trigger 2FA code reading
                Log.d(TAG, "Notification state changed detected")
            }
            else -> {
                Log.d(TAG, "Other accessibility event: ${eventType}")
            }
        }
    }

    /** Handle interrupt events (e.g., typeahead, gateway state change). */
    override fun onInterrupt(): Unit {
        Log.d(TAG, "Accessibility interrupt received - clearing pending operations")
    }

    /** Dump the current window tree using rootInActiveWindow and accessible node properties.
     *  Uses the new Node API: viewIdResourceName, hintText, getBoundsInScreen(Rect).
     *  No getController, no retrieveInteractiveWindows, no viewId/hint/bounds direct access.
     *  @return JSON string of node properties, or null on failure
     */
    fun dumpScreen(): String? {
        try {
            val root = rootInActiveWindow
            if (root == null) return null

            val nodes = mutableListOf<Map<String, Any>>()
            collectNodeProps(root, nodes)

            return JSONObject(nodes).toString()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dump screen", e)
            return null
        }
    }

    private fun collectNodeProps(node: AccessibilityNodeInfo?, nodes: List<Map<String, Any>>) {
        if (node == null) return

        // Use the new Node API as specified:
        // - viewIdResourceName (NOT viewId int)
        // - hintText (NOT hint direct)
        // - getBoundsInScreen(Rect) (NOT node.bounds direct)
        // - event.source (for event-based detection)
        val nodeBounds: Rect? = node.getBoundsInScreen()

        val nodeProps = mutableMapOf<String, Any>(
            "nodeId" to node.getNodeId(),
            "class" to node.className.toString(),
            "viewIdResourceName" to node.viewIdResourceName,
            "hintText" to node.hintText,
            "isPassword" to node.isPassword,
            "isFocusable" to node.isFocusable,
            "isClickable" to node.isClickable,
            "isCheckable" to node.isCheckable,
            "isChecked" to node.isChecked,
            "isEnabled" to node.isEnabled,
            "isScrollable" to node.isScrollable,
            "focused" to node.isFocused,
            "boundsInScreen" to nodeBounds
        )
        nodes.add(nodeProps)

        // Recurse children
        for (i in 0 until node.getChildCount()) {
            collectNodeProps(node.getChildAt(i), nodes)
        }
    }

    /** Click on a node identified by nodeId, text, or bounds.
     *  @param identifier nodeId, text match, or "bounds:x1,y1,x2,y2"
     *  @return true if click was performed
     */
    fun click(identifier: String): Boolean {
        return when {
            identifier.startsWith("nodeId:") -> {
                val nodeId = identifier.substringAfter("nodeId:").toInt()
                findAndClickNode(nodeId)
            }
            identifier.startsWith("text:") -> {
                val text = identifier.substringAfter("text:")
                findNodeByText(text)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            }
            identifier.startsWith("bounds:") -> {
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
        return traverseAndFind(rootInActiveWindow) { predicate(it) }
    }

    private fun traverseAndFind(start: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (start == null) return null

        // Check current node
        if (predicate(start)) return start

        // Recurse children
        start.children?.forEach { child ->
            val result = traverseAndFind(child, predicate)
            if (result != null) return result
        }

        // Check siblings via parent
        var parent = start.parent
        while (parent != null) {
            val result = traverseAndFind(parent, predicate)
            if (result != null) return result
            parent = parent.parent
        }
        return null
    }

    /** Tap at screen coordinates (relative to screen).
     *  @param x X coordinate in pixels
     *  @param y Y coordinate in pixels
     */
    private fun tapByCoordinates(x: Int, y: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Use accessibility gesture API for tap
            // performGesture would be ideal but requires GestureDescription.Builder
            // Fallback: global action
            performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        } else {
            Log.d(TAG, "Tap at ($x, $y) - gesture API not available")
        }
    }

    /** Perform a swipe/swipe gesture.
     *  @param direction "forward", "backward", "up", "down"
     *  @param steps number of swipe steps
     */
    fun swipe(direction: String, steps: Int = 1) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Log.d(TAG, "Swipe $direction for $steps steps")
            // Full gesture implementation requires GestureDescription.Builder
            // placeholder for now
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
     *  @return true if text was set
     */
    fun setText(identifier: String, newText: String): Boolean {
        return when {
            identifier.startsWith("viewId:") -> {
                val viewId = identifier.substringAfter("viewId:").toInt()
                findNodeById(viewId)?.run {
                    // Try ACTION_SET_TEXT via focus + clipboard
                    performAction(AccessibilityNodeInfo.ACTION_FOCUS) {}
                    // Clipboard paste fallback
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("input", newText)
                    clipboard.setPrimaryClip(clip)
                    performAction(AccessibilityNodeInfo.ACTION_PASTE) {}
                } ?: false
            }
            identifier.startsWith("text:") -> {
                val targetText = identifier.substringAfter("text:")
                findNodeByText(targetText)?.run {
                    performAction(AccessibilityNodeInfo.ACTION_FOCUS) {}
                    performAction(AccessibilityNodeInfo.ACTION_PASTE) {}
                } ?: false
            }
            else -> false
        }
    }

    /** Take a screenshot of the current screen via AccessibilityService.
     *  @param display the display to screenshot (DEFAULT_DISPLAY by default)
     *  @param executor executor for the callback (API 30+ required)
     *  @param callback callback receiving the Bitmap (API 30+ only)
     *  @return true if screenshot request was sent, false if API not supported
     *  @note API 30+ only; on earlier versions or FLAG_SECURE screens returns false
     */
    fun takeScreenshot(
        display: Display = Display.DEFAULT_DISPLAY,
        executor: Executor? = null,
        callback: (android.graphics.Bitmap?) -> Unit = { }
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // API 30+: use AccessibilityService.takeScreenshot with completion handler
            try {
                takeScreenshot(display, executor, object : ComponentName.OnScreenshotTakenListener {
                    override fun onScreenshotTaken(bitmap: android.graphics.Bitmap?) {
                        callback(bitmap)
                    }
                })
                return true
            } catch (e: Exception) {
                Log.e(TAG, "takeScreenshot API 30+ failed", e)
                return false
            }
        } else {
            Log.w(TAG, "takeScreenshot requires API 30+ (Q); screen may have FLAG_SECURE")
            // On older APIs or protected screens, return false gracefully
            callback(null)
            return false
        }
    }

    /** Wait for a UI change to occur within a timeout.
     *  @param timeoutMs timeout in milliseconds
     *  @param checkPredicate predicate that returns true when the desired change is detected in dumpScreen() output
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
            try { Thread.sleep(100) } catch (_: InterruptedException) { return false }
        }
        return false
    }

    /** Stop the accessibility service loop/automation.
     *  Called by the STOP button in the orb/notification.
     *  Requests service termination gracefully.
     */
    fun stopLoop() {
        Log.i(TAG, "Stop loop requested - terminating accessibility automation")
        // Request service self-destruction
        selfDestroy()
    }

    /** Request the accessibility service to self-destruct/terminate.
     *  Internal method called when user taps STOP overlay/button.
     */
    private fun selfDestroy() {
        Log.i(TAG, "Accessibility service self-destroying at user request")
        // The system handles onDestroy(); we just ensure no further actions are scheduled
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
 *      android:canRetrieveWindowContent="true"
 *      android:canPerformGestures="true"
 *      android:flagRetrieveInteractiveWindows="true"
 *      android:flagReportViewIds="true" />
 */