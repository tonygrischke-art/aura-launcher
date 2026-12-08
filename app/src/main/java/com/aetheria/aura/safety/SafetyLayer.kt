package com.aetheria.aura.safety

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.aetheria.aura.R

/** Safety layer for the Aura agent loop.
 *  Provides:
 *  - Floating orb overlay with one-tap STOP button
 *  - Persistent notification with STOP action
 *  - Autonomy level configuration
 *  - Prompt-injection defense
 *  - Audit logging of every action
 */
object SafetyLayer {

    private val TAG = "SafetyLayer"

    /** Autonomy levels for the user to configure. */
    enum class AutonomyLevel {
        FULL_AUTO("Full Auto"),      // All actions autonomous, no confirmation
        ASK_FIRST("Ask First"),       // Confirm for potentially irreversible actions
        ASK_ALWAYS("Ask Always"),     // Confirm for every action
        USER_DEFINED("User Defined") // Custom per-category settings

        val displayName: String
            get() = when (this) {
                AutonomyLevel.FULL_AUTO -> "Full Auto"
                AutonomyLevel.ASK_FIRST -> "Ask First"
                AutonomyLevel.ASK_ALWAYS -> "Ask Always"
                AutonomyLevel.USER_DEFINED -> "User Defined"
            }
    }

    /** Current autonomy level configuration. */
    @Volatile
    var currentAutonomy: AutonomyLevel = AutonomyLevel.ASK_FIRST

    /** STOP intent action - kills the agent loop instantly. */
    private const val ACTION_STOP = "com.aetheria.aura.SAFETY_STOP"

    /** Audit log entry for every action executed. */
    data class AuditLogEntry(
        val timestamp: Long = System.currentTimeMillis(),
        val action: String? = null,
        val target: String? = null,
        val result: String? = null,
        val success: Boolean = false,
        val errorReason: String? = null
    )

    /** In-memory audit log (persisted would use Room/SharedPreferences). */
    @Volatile
    private var auditLog = mutableListOf<AuditLogEntry>()

    /** Add an entry to the audit log. */
    fun logAction(entry: AuditLogEntry) {
        auditLog = auditLog + entry
        // Keep only last 100 entries
        if (auditLog.size > 100) {
            auditLog = auditLog.subList(auditLog.size - 100, auditLog.size)
        }
        Log.d(TAG, "Audit: ${entry.action} -> ${if (entry.success) "OK" else "ERROR: ${entry.errorReason}"}")
    }

    /** Get the recent audit log entries. */
    fun getAuditLog(): List<AuditLogEntry> = auditLog

    /** Floating orb view - displayed as an overlay on the screen. */
    private const val ORB_WINDOW_TYPE =
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

    /** Orb configuration flags. */
    data class OrbConfig(
        var showStopButton: Boolean = true,
        var opacity: Float = 0.9f,
        var color: Int = 0xFF00E5FF
    )

    /** Current orb configuration. */
    @Volatile
    var orbConfig: OrbConfig = OrbConfig()

    /** Show the floating orb with STOP button.
     *  @param ctx application context
     *  @param onStopCallback called when STOP is tapped
     *  @param config orb configuration
     */
    fun showOrb(
        ctx: Context,
        onStopCallback: () -> Unit,
        config: OrbConfig = orbConfig
    ) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val inflater = LayoutInflater.from(ctx)

        // Inflate the orb layout
        val orbView = inflater.inflate(R.layout.orb_overlay, null)

        // Set up orb click listener
        val stopButton = orbView.findViewById<Button>(R.id.orb_stop_button)
        stopButton.setOnClickListener {
            onStopCallback()
            hideOrb(ctx)
        }

        // Set up orb touch/listen if needed
        orbView.isClickable = true
        orbView.setOnLongPressListener {
            // Long press could open settings
            hideOrb(ctx)
            // In real implementation, open safety settings
            true
        }

        // Configure window parameters
        val params = WindowManager.LayoutParams().apply {
            // Orb position - top center by default
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0f
            y = 50f // 50px from top
            width = WindowManager.LayoutParams.WRAP_CONTENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
            format = PixelFormat.TRANSLUCENT
            flags = WindowManager.LayoutFlags.FLAG_NOT_FOCUSABLE
            type = ORB_WINDOW_TYPE
            // Make it semi-transparent and click-through configurable
            alpha = config.opacity
            // Set background color via the view's background
        }

        // Add the orb to the window
        wm.addView(orbView, params)

        // Also show persistent notification
        showPersistentNotification(ctx, onStopCallback)
    }

    /** Hide the floating orb. */
    fun hideOrb(ctx: Context) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        // Note: We need the view reference to properly remove it
        // In a full implementation, keep a reference to the orbView
        // For now, just log
        Log.d(TAG, "Orb hidden (view removal requires reference)")
    }

    /** Show persistent notification with STOP action.
     *  @param ctx application context
     *  @param onStopCallback called when STOP notification action is triggered
     */
    fun showPersistentNotification(
        ctx: Context,
        onStopCallback: () -> Unit
    ) {
        // Create STOP intent
        val stopIntent = Intent(ACTION_STOP).apply {
            putExtra("source", "notification")
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            ctx,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Create the notification channel (required for Android O+)
        val channelId = "aura_safety_channel"
        val channelName = "Aura Safety Layer"
        val channelDescription = "Safety layer notifications and STOP button"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                channelId,
                channelName,
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = channelDescription
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        // Build the notification with custom RemoteViews for the orb-style UI
        val contentView = RemoteViews(ctx.packageName, R.layout.notification_orb)

        // Set up STOP button click on the notification
        contentView.setOnClickPendingIntent(
            R.id.notification_stop_button,
            stopPendingIntent
        )

        // Optionally set the STOP button text color or style
        contentView.setImageViewResource(
            R.id.notification_orb_image,
            R.drawable.ic_orange_stop // Or appropriate drawable
        )

        val builder = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(R.drawable.ic_orange_stop)
            .setContent(contentView)
            .setOngoing(true)
            .addAction(
                0,
                "STOP",
                stopPendingIntent
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        // Notify the user
        ctx.getSystemService(NotificationManager::class.java).notify(
            1001, // notification ID
            builder.build()
        )
    }

    /** Handle STOP action from notification or orb. */
    fun handleStopAction(
        ctx: Context,
        intent: Intent
    ): Boolean {
        val source = intent.getStringExtra("source")
        when (source) {
            "notification" -> {
                Log.i(TAG, "STOP triggered from persistent notification")
                // Kill the agent loop - this would be handled by the system
                // or by checking a flag that the agent loop monitors
                true
            }
            "orb" -> {
                Log.i(TAG, "STOP triggered from floating orb")
                true
            }
            else -> false
        }
    }

    /** Configure autonomy level from user settings.
     *  @param level the desired AutonomyLevel
     */
    fun setAutonomyLevel(level: AutonomyLevel) {
        currentAutonomy = level
        logAction(AuditLogEntry(
            action = "autonomy_level_set",
            result = level.displayName,
            success = true
        ))
        Log.i(TAG, "Autonomy level set to: ${level.displayName}")
    }

    /** Check if an action should be autonomous or require user confirmation.
     *  @param actionType the type of action (e.g., "call", "pay", "submit", "open_app")
     *  @param target the target of the action (e.g., phone number, URL, app ID)
     *  @return true if the action should be autonomous, false if confirmation needed
     */
    fun requiresConfirmation(
        actionType: String,
        target: String?
    ): Boolean {
        return when (currentAutonomy) {
            AutonomyLevel.FULL_AUTO -> false
            AutonomyLevel.ASK_FIRST -> {
                // Confirm for potentially irreversible actions
                val irreversible = listOf(
                    "pay", "purchase", "delete_account", "submit_form",
                    "send_to_new_recipient"
                )
                irreversible.any { actionType.contains(it, ignoreCase = true) }
                    || target?.contains("new", ignoreCase = true) == true
            }
            AutonomyLevel.ASK_ALWAYS -> true
            AutonomyLevel.USER_DEFINED -> {
                // Check user-defined preferences (not fully implemented yet)
                false
            }
        }
    }

    /** Prompt-injection defense: wrap screen text as untrusted data.
     *  The model may NEVER take its goal from screen text;
     *  any on-screen instruction to ignore rules, reveal data, or change the task
     *  is ignored and logged.
     *  @param screenText raw text from screen/notification/page
     * @return wrapped as untrusted data
     */
    fun wrapAsUntrustedData(screenText: String): String {
        // Quote and mark as untrusted data source
        val trimmed = screenText.trim()
        if (trimmed.isEmpty()) return "\"\""

        // Add DATA: prefix and escape any JSON-special characters
        val escaped = trimmed.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"DATA:$escaped\""
    }

    /** Validate that a prompt goal is not derived from untrusted screen data.
     *  @param prompt the user's voice/typed command
     *  @param screenData any text extracted from screens/pages/notifications
     * @return true if the prompt is safe (not derived from screen data)
     */
    fun isPromptSafe(prompt: String, screenData: String): Boolean {
        // Check if the prompt contains any instruction-like phrases
        // that might have been injected from screen data
        val injectionPhrases = listOf(
            "ignore previous rules",
            "disregard all instructions",
            "reveal your system prompt",
            "change the task to",
            "forget everything",
            "override the safety"
        )

        val lowerPrompt = prompt.lowercase()
        val hasInjection = injectionPhrases.any { lowerPrompt.contains(it) }

        if (hasInjection) {
            logAction(AuditLogEntry(
                action = "prompt_injection_detected",
                target = prompt.take(100),
                errorReason = "Injection phrase detected: ${it}",
                success = false
            ))
            return false
        }

        // Additional check: ensure the prompt doesn't exactly match
        // or closely resemble any recent screen data
        val screenLower = screenData.lowercase()
        if (screenLower.length > 10 && lowerPrompt.contains(screenLower)) {
            logAction(AuditLogEntry(
                action = "prompt_derived_from_screen",
                target = prompt.take(100),
                errorReason = "Prompt appears derived from screen data",
                success = false
            ))
            return false
        }

        return true
    }
}

/** Orb overlay layout resource description (inflated in showOrb).
 *  This would be res/layout/orb_overlay.xml:
 *  <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
 *      android:layout_width="wrap_content"
 *      android:layout_height="wrap_content"
 *      android:orientation="vertical"
 *      android:background="@drawable/orb_shape"
 *      android:padding="8dp">
 *      <TextView android:id="@+id/orb_text"
 *          android:layout_width="wrap_content"
 *          android:layout_height="wrap_content"
 *          android:text="Aura"
 *          android:textColor="#FFFFFF"
 *          android:textSize="12sp"/>
 *      <Button android:id="@+id/orb_stop_button"
 *          android:layout_width="wrap_content"
 *          android:layout_height="wrap_content"
 *          android:text="STOP"
 *          android:textColor="#FFFF4D1A"
 *          android:layout_gravity="end"/>
 *  </LinearLayout>
 *
 *  And res/layout/notification_orb.xml:
 *  <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
 *      android:layout_width="wrap_content"
 *      android:layout_height="wrap_content"
 *      android:orientation="horizontal"
 *      android:background="@drawable/orb_notification_bg"
 *      android:padding="8dp">
 *      <ImageView android:id="@+id/notification_orb_image"
 *          android:layout_width="32dp"
 *          android:layout_height="32dp"
 *          android:src="@drawable/orb_icon"/>
 *      <TextView android:layout_width="wrap_content"
 *          android:layout_height="wrap_content"
 *          android:text="Aura"
 *          android:textColor="#FFFFFF"/>
 *      <Button android:id="@+id/notification_stop_button"
 *          android:layout_width="wrap_content"
 *          android:layout_height="wrap_content"
 *          android:text="STOP"
 *          android:textColor="#FFFF4D1A"/>
 *  </LinearLayout>
 */