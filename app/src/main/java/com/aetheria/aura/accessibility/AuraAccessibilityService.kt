package com.aetheria.aura.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray

// Tag for log messages
private const val TAG = "AuraAccessibilityService"

/** Main Accessibility Service for Aura.
 *  Handles screen dumping, node actions, screenshot capture, and event monitoring.
 *  Service configuration is set in onServiceConnected() rather than onInitialize().
 *  Configured via AndroidManifest.xml with intent-filter and meta-data pointing to
 *  res/xml/accessibility_service_config.xml.
 */
class AuraAccessibilityService : AccessibilityService() {

    companion object {
        /** Singleton-ish handle so other components (AgentLoop) can reach the running service. */
        @Volatile
        var instance: AuraAccessibilityService? = null
            private set

        /** The service's own WindowManager — required to add TYPE_ACCESSIBILITY_OVERLAY windows. */
        @Volatile
        var overlayWindowManager: WindowManager? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        overlayWindowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        // Configure service capabilities after connection establishment.
        // NOTE: canRetrieveWindowContent/canPerformGestures come from
        // res/xml/accessibility_service_config.xml; API 36 stubs only expose
        // FLAG_REPORT_VIEW_IDS programmatically.
        val info = serviceInfo
        if (info != null) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            serviceInfo = info
            Log.i(TAG, "Accessibility service connected with flags: ${info.flags}")
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        overlayWindowManager = null
        super.onDestroy()
    }

    /** Handle accessibility events from the system. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                Log.d(TAG, "Window state changed detected")
                publishScreenContext(event)
            }
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED ->
                Log.d(TAG, "Notification state changed detected")
            else ->
                Log.d(TAG, "Other accessibility event: ${event.eventType}")
        }
    }

    /** Handle interrupt events. */
    override fun onInterrupt() {
        Log.d(TAG, "Accessibility interrupt received - clearing pending operations")
    }

    /** Packages whose windows are never the "real app" the user is in —
      *  keyboards, system UI, IMEs, and accessibility overlays. When one of
      *  these is foreground, we keep the last real app context instead of
      *  showing "You're in: Samsung Keyboard". */
     private val IGNORED_WINDOW_PACKAGES = setOf(
         // Keyboards / IMEs
         "com.samsung.android.onekey",
         "com.samsung.android.inputmethod",
         "com.sec.android.inputmethod",
         "com.android.inputmethod.latin",
         "com.google.android.inputmethod.latin",
         "com.touchtype.swiftkey",
         "com.adroid.ime",
         // System UI / shell
         "com.android.systemui",
         "com.android.server.status",
         // Accessibility / overlay services
         "com.aetheria.aura",
     )

     /** Publish the foreground app (plus a few raw text samples) to
      * [com.aetheria.aura.ui.ScreenContextState] for the home screen's context
      * chip. Never publishes Aura's own window, never publishes keyboard or
      * system-UI windows, and keeps the last real app context when an ignored
      * window is foreground. Local state only — nothing leaves the device. */
     private fun publishScreenContext(event: AccessibilityEvent) {
         try {
             val pkg = event.packageName?.toString()
             if (pkg.isNullOrBlank() || pkg == packageName || pkg in IGNORED_WINDOW_PACKAGES) return
             val pm = packageManager
             val label = try {
                 pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
             } catch (e: Exception) {
                 pkg
             }
             val samples = event.text
                 .mapNotNull { it?.toString() }
                 .filter { it.isNotBlank() }
                 .take(3)
             com.aetheria.aura.ui.ScreenContextState.update(
                 com.aetheria.aura.ui.ScreenContext(
                     packageName = pkg,
                     appLabel = label,
                     samples = samples
                 )
             )
         } catch (e: Exception) {
             Log.w(TAG, "publishScreenContext failed: ${e.message}")
         }
     }

    /** Dump the current window tree as a JSON string.
     *  @return JSON array of node property maps, or null on failure
     */
    fun dumpScreen(): String? {
        return try {
            val root = rootInActiveWindow ?: return null
            val nodes = mutableListOf<Map<String, Any?>>()
            collectNodeProps(root, nodes)
            JSONArray(nodes).toString()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dump screen", e)
            null
        }
    }

    private fun collectNodeProps(node: AccessibilityNodeInfo?, nodes: MutableList<Map<String, Any?>>) {
        if (node == null) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        val nodeProps = mutableMapOf<String, Any?>(
            "class" to node.className?.toString(),
            "viewIdResourceName" to node.viewIdResourceName,
            "text" to node.text?.toString(),
            "hintText" to node.hintText?.toString(),
            "isPassword" to node.isPassword,
            "isFocusable" to node.isFocusable,
            "isClickable" to node.isClickable,
            "isCheckable" to node.isCheckable,
            "isChecked" to node.isChecked,
            "isEnabled" to node.isEnabled,
            "isScrollable" to node.isScrollable,
            "focused" to node.isFocused,
            "boundsInScreen" to bounds.toShortString()
        )
        nodes.add(nodeProps)

        for (i in 0 until node.childCount) {
            collectNodeProps(node.getChild(i), nodes)
        }
    }

    /** Click on a node identified by nodeId, text, or bounds.
     *  @param identifier nodeId, text match, or "bounds:x1,y1,x2,y2"
     *  @return true if click was performed
     */
    fun click(identifier: String): Boolean {
        return when {
            identifier.startsWith("viewId:") -> {
                val viewId = identifier.substringAfter("viewId:")
                findNodeByCondition { it.viewIdResourceName == viewId }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            }
            identifier.startsWith("text:") -> {
                val text = identifier.substringAfter("text:")
                findNodeByText(text)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            }
            identifier.startsWith("bounds:") -> {
                val parts = identifier.substringAfter("bounds:").split(",")
                if (parts.size == 4) {
                    val left = parts[0].toInt()
                    val top = parts[1].toInt()
                    val right = parts[2].toInt()
                    val bottom = parts[3].toInt()
                    tapByCoordinates((left + right) / 2, (top + bottom) / 2)
                    true
                } else false
            }
            else -> false
        }
    }

    fun findNodeByText(text: String): AccessibilityNodeInfo? {
        return findNodeByCondition { it.text?.toString()?.contains(text, ignoreCase = true) == true }
    }

    private fun findNodeByCondition(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        return traverseAndFind(rootInActiveWindow, predicate)
    }

    private fun traverseAndFind(
        start: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (start == null) return null
        if (predicate(start)) return start
        for (i in 0 until start.childCount) {
            val result = traverseAndFind(start.getChild(i), predicate)
            if (result != null) return result
        }
        return null
    }

    /** Tap at screen coordinates via a tap gesture (API 24+). */
    private fun tapByCoordinates(x: Int, y: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val path = android.graphics.Path().apply {
                moveTo(x.toFloat(), y.toFloat())
                lineTo(x.toFloat(), y.toFloat())
            }
            val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
                path, 0, 50
            )
            val gesture = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } else {
            Log.d(TAG, "Tap at ($x, $y) - gesture API not available")
        }
    }

    /** Perform a swipe gesture.
     *  @param direction "up", "down", "left", "right"
     *  @param steps number of swipe repetitions
     */
    fun swipe(direction: String, steps: Int = 1) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            Log.d(TAG, "Swipe not available below API 24")
            return
        }
        val display = getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        display?.defaultDisplay?.getRealMetrics(metrics)
        val cx = metrics.widthPixels / 2f
        val cy = metrics.heightPixels / 2f
        val dist = metrics.heightPixels / 3f

        val (fromX, fromY, toX, toY) = when (direction.lowercase()) {
            "up" -> listOf(cx, cy + dist, cx, cy - dist)
            "down" -> listOf(cx, cy - dist, cx, cy + dist)
            "left" -> listOf(cx + dist, cy, cx - dist, cy)
            "right" -> listOf(cx - dist, cy, cx + dist, cy)
            else -> {
                Log.w(TAG, "Unknown swipe direction: $direction")
                return
            }
        }
        repeat(steps) {
            val path = android.graphics.Path().apply {
                moveTo(fromX, fromY)
                lineTo(toX, toY)
            }
            val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
                path, 0, 200
            )
            val gesture = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        }
        Log.d(TAG, "Swipe $direction x$steps")
    }

    /** Scroll the current screen in the given direction. */
    fun scroll(direction: String) {
        swipe(if (direction == "forward") "down" else "up")
    }

    /** Set text in a node identified by text or viewId, via focus + clipboard paste. */
    fun setText(identifier: String, newText: String): Boolean {
        val node = when {
            identifier.startsWith("viewId:") ->
                findNodeByCondition { it.viewIdResourceName == identifier.substringAfter("viewId:") }
            identifier.startsWith("text:") ->
                findNodeByText(identifier.substringAfter("text:"))
            else -> null
        } ?: return false

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("input", newText))
        return node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) &&
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    /** Take a screenshot of the given display (API 33+).
     *  @return true if the request was dispatched
     */
    fun takeScreenshot(
        display: Int = Display.DEFAULT_DISPLAY,
        callback: (android.graphics.Bitmap?) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return try {
                takeScreenshot(display, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        val bitmap = android.graphics.Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        buffer.close()
                        callback(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "Screenshot failed with code $errorCode")
                        callback(null)
                    }
                })
                true
            } catch (e: Exception) {
                Log.e(TAG, "takeScreenshot failed", e)
                false
            }
        }
        Log.w(TAG, "takeScreenshot requires API 33+")
        callback(null)
        return false
    }

    /** Wait for a UI change to occur within a timeout.
     *  @return true if the predicate matched dumpScreen() output within timeoutMs
     */
    fun waitForChange(timeoutMs: Long, checkPredicate: (String?) -> Boolean): Boolean {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            val currentScreen = dumpScreen()
            if (currentScreen != null && checkPredicate(currentScreen)) {
                return true
            }
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    /** Stop automation. Called by the STOP button in the orb/notification. */
    fun stopLoop() {
        Log.i(TAG, "Stop loop requested")
    }
}
