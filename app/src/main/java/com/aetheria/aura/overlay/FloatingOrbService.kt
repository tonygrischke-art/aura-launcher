package com.aetheria.aura.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.aetheria.aura.CommandRouter
import com.aetheria.aura.RoutedCommand
import com.aetheria.aura.accessibility.AuraAccessibilityService
import kotlin.math.min

/**
 * FloatingOrbService — a persistent, system-wide floating orb overlay for Eve.
 *
 * Three states:
 *   Collapsed — draggable circular orb (Iris Glow / Violet Halo) edge-docked on release.
 *   Radial Quick-Ring (long-press) — Voice Command, Read Screen, Quick Action, Open Full Eve.
 *   Mini Command Deck (tap) — context chip, last chat bubbles, input + mic toggle.
 *
 * Routes every command through [CommandRouter] so local actions, SafetyLevel gating, and
 * action_parsed/dispatched/result logs match the main app. Nothing leaves the device.
 */
class FloatingOrbService : Service() {

    companion object {
        private const val TAG = "AURA_FLOATING_ORB"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "aura_orb_channel"
        const val CHANNEL_NAME = "Eve Orb"
        var isRunning: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private lateinit var orbView: OrbView
    private lateinit var deckView: FrameLayout
    private var deckParams: WindowManager.LayoutParams? = null
    private var params: WindowManager.LayoutParams? = null
    private var pulseHandler: Handler? = null
    private var pulseRunnable: Runnable? = null
    private var listening = false
    private var deckShowing = false

    // Panel 1: subtle continuous NPU/voice-state pulse while the orb is collapsed/idle.
    private var idleAngle = 0f
    private var idleHandler: Handler? = null
    private var idleRunnable: Runnable? = null

    // Drag state (Float)
    private var initialX = 0f
    private var initialY = 0f
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        isRunning = true
        startForeground(NOTIFICATION_ID, buildNotification())
        Log.i(TAG, "FloatingOrbService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        addOrb()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopPulse()
        stopIdlePulse()
        removeDeck()
        if (orbView.parent != null) {
            windowManager.removeView(orbView)
        }
        super.onDestroy()
    }

    /** Build the persistent foreground notification with a show/hide toggle. */
    private fun buildNotification(): Notification {
        val channel = NotificationChannel(
            CHANNEL_ID, CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps Eve's floating orb alive" }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)

        val toggleIntent = Intent(this, FloatingOrbService::class.java).apply {
            action = "com.aetheria.aura.overlay.TOGGLE_ORB"
        }
        val togglePending = PendingIntent.getService(
            this, 0, toggleIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Eve Orb")
            .setContentText("Floating mic and quick actions active")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Hide Orb",
                togglePending
            ).build())
            .build()
    }

    /** Add the orb to the window manager. */
    private fun addOrb() {
        if (::orbView.isInitialized && orbView.parent != null) return
        params = buildOverlayParams()
        // Panel 1: collapsed idle orb — edge-docked on the right at ~57% screen height.
        val display = windowManager.defaultDisplay
        val width = display.width
        val height = display.height
        params?.let { p ->
            p.x = width - 104
            p.y = (height * 0.57f).toInt() - 52
            startIdlePulse()
            windowManager.addView(orbView, p)
            Log.i(TAG, "orb overlay added at (${p.x}, ${p.y})")
        }
    }

    private fun buildOverlayParams(): WindowManager.LayoutParams {
        val type = if (canUseAccessibilityOverlay()) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
    }

    /** TYPE_ACCESSIBILITY_OVERLAY is available when our accessibility service is bound. */
    private fun canUseAccessibilityOverlay(): Boolean {
        return AuraAccessibilityService.instance != null
    }

    /** Orb view: circular, draggable, edge-snapping, pulses when listening. */
    private inner class OrbView(context: Context) : View(context) {
        private val paint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        private val ringPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val accent: Int = 0xFF7CE8FF.toInt()   // Iris Glow
        private val halo: Int = 0xFFC084FC.toInt()     // Violet Halo
        private var angle = 0f

        var listening: Boolean = false
            set(value) {
                field = value
                if (value) startPulse() else stopPulse()
                invalidate()
            }

        init {
            setOnTouchListener(android.view.View.OnTouchListener { _, event ->
                onOrbTouch(event)
                true
            })
            setOnLongClickListener {
                showQuickRing()
                true
            }
        }

        private fun onOrbTouch(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = (params?.x ?: 0).toFloat()
                    initialY = (params?.y ?: 0).toFloat()
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    params?.let { p ->
                        p.x = (initialX + event.rawX - initialTouchX).toInt()
                        p.y = (initialY + event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(this@OrbView, p)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = kotlin.math.abs(event.rawX - initialTouchX)
                    val dy = kotlin.math.abs(event.rawY - initialTouchY)
                    if (dx < 24f && dy < 24f) {
                        toggleDeck()
                    } else {
                        snapToEdge()
                    }
                }
            }
        }

        private fun snapToEdge() {
            val display = windowManager.defaultDisplay
            val width = display.width
            val orbW = orbView.width
            val cx = (initialX + (params?.width ?: orbW).toFloat()) / 2f
            params?.let { p ->
                p.x = if (cx < width / 2f) 0 else width - orbW
                windowManager.updateViewLayout(this@OrbView, p)
            }
        }

        fun startPulse() {
            stopPulse()
            pulseHandler = Handler(Looper.getMainLooper())
            pulseRunnable = object : Runnable {
                override fun run() {
                    angle = (angle + 12f) % 360f
                    invalidate()
                    pulseHandler?.postDelayed(this, 20L)
                }
            }
            pulseRunnable?.let { pulseHandler?.post(it) }
        }

        fun stopPulse() {
            pulseHandler?.removeCallbacks(pulseRunnable ?: return)
            pulseRunnable = null
            pulseHandler = null
            angle = 0f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val baseR = min(width.toFloat(), height.toFloat()) * 0.38f

            // Outer iridescent halo ring (pulses when listening)
            val haloR = baseR * 1.5f + (if (listening) 6f * kotlin.math.sin(angle * kotlin.math.PI / 180f).toFloat() else 0f)
            ringPaint.color = halo
            ringPaint.setAlpha(if (listening) 120 else (70f + 18f * kotlin.math.sin(idleAngle * 3.141592653589793f / 180f)).toInt().coerceIn(0, 255))
            ringPaint.strokeWidth = 8f
            canvas.drawCircle(cx, cy, haloR, ringPaint)

            // Primary glow ring
            ringPaint.color = accent
            ringPaint.setAlpha(if (listening) 255 else 160)
            ringPaint.strokeWidth = 4f
            canvas.drawCircle(cx, cy, baseR * 1.25f, ringPaint)

            // Orb body — ~40% idle opacity with subtle NPU/voice state pulse (panel 1).
            val idleScale = 1f + 0.05f * kotlin.math.sin(idleAngle * 3.141592653589793f / 180f)
            paint.color = if (listening) accent else 0x667CE8FF.toInt()
            canvas.drawCircle(cx, cy, if (listening) baseR else baseR * idleScale, paint)

            // Center mic dot
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(cx, cy, baseR * 0.28f, paint)
        }
    }

    private fun startPulse() {
        orbView.listening = true
    }

    private fun stopPulse() {
        orbView.listening = false
    }

    /** Subtle continuous NPU/voice-state pulse for the collapsed idle orb (panel 1). */
    private fun startIdlePulse() {
        stopIdlePulse()
        idleHandler = Handler(Looper.getMainLooper())
        idleRunnable = object : Runnable {
            override fun run() {
                idleAngle = (idleAngle + 3f) % 360f
                orbView.invalidate()
                idleHandler?.postDelayed(this, 40L)
            }
        }
        idleRunnable?.let { idleHandler?.post(it) }
    }

    private fun stopIdlePulse() {
        idleHandler?.removeCallbacks(idleRunnable ?: return)
        idleRunnable = null
        idleHandler = null
    }

    /** Toggle the mini command deck. */
    private fun toggleDeck() {
        if (deckShowing) removeDeck() else showDeck()
    }

    private fun showDeck() {
        if (deckShowing) return
        deckShowing = true
        deckParams = buildOverlayParams()
        deckParams?.let { p ->
            p.width = WindowManager.LayoutParams.WRAP_CONTENT
            p.height = WindowManager.LayoutParams.WRAP_CONTENT
            p.x = 120
            p.y = 260
            deckView = buildDeckView()
            windowManager.addView(deckView, p)
            Log.i(TAG, "command deck shown")
        }
    }

    private fun removeDeck() {
        if (!deckShowing) return
        deckShowing = false
        if (deckView.parent != null) {
            windowManager.removeView(deckView)
        }
    }

    /** Build the frosted command deck card. */
    private fun buildDeckView(): FrameLayout {
        val container = FrameLayout(applicationContext)
        container.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )

        val card = LinearLayout(applicationContext)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundColor(0xCCDCE3EA.toInt()) // Frost Surface #DCE3EA semi-transparent
        card.setPadding(20, 20, 20, 20)
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        lp.gravity = Gravity.CENTER
        container.addView(card, lp)

        // Context chip
        val chip = TextView(applicationContext)
        chip.text = contextChip()
        chip.setTextColor(0xFF000000.toInt())
        chip.setTextSize(14f)
        chip.setPadding(0, 0, 0, 12)
        card.addView(chip)

        // Mic button row
        val row = LinearLayout(applicationContext)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        val micBtn = ImageButton(applicationContext)
        micBtn.setImageResource(android.R.drawable.ic_input_get)
        micBtn.setBackgroundColor(0xFF7CE8FF.toInt())
        val micLp = LinearLayout.LayoutParams(56, 56)
        micLp.setMargins(0, 0, 12, 0)
        row.addView(micBtn, micLp)

        val input = EditText(applicationContext)
        input.setHint("Ask Eve…")
        input.setTextColor(0xFF000000.toInt())
        input.setHintTextColor(0x7F000000.toInt())
        input.setBackgroundColor(0xFFFFFFFF.toInt())
        input.setSingleLine()
        val inLp = LinearLayout.LayoutParams(0, 56, 1f)
        inLp.setMargins(0, 0, 12, 0)
        row.addView(input, inLp)

        val sendBtn = Button(applicationContext)
        sendBtn.setText("Send")
        sendBtn.setTextColor(0xFFFFFFFF.toInt())
        sendBtn.setBackgroundColor(0xFF7CE8FF.toInt())
        row.addView(sendBtn)

        card.addView(row)

        // Quick actions
        val qaRow = LinearLayout(applicationContext)
        qaRow.orientation = LinearLayout.HORIZONTAL
        qaRow.gravity = Gravity.CENTER
        val actions = listOf("Home" to "home", "Back" to "back", "Scroll ↓" to "scroll down")
        actions.forEach { (label, cmd) ->
            val b = Button(applicationContext)
            b.setText(label)
            b.setTextColor(0xFF000000.toInt())
            b.setBackgroundColor(0xFFFFFFFF.toInt())
            b.setOnClickListener {
                handleVoiceText(cmd)
                removeDeck()
            }
            val blp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            blp.setMargins(6, 8, 6, 8)
            qaRow.addView(b, blp)
        }
        card.addView(qaRow)

        // Close on outside tap
        container.setOnClickListener { removeDeck() }
        card.setOnClickListener { /* don't propagate to close */ }

        micBtn.setOnClickListener {
            toggleListening()
        }
        sendBtn.setOnClickListener {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                handleVoiceText(t)
                removeDeck()
            }
        }

        return container
    }

    private fun contextChip(): String {
        return "Eve ready"
    }

    private fun toggleListening() {
        if (listening) {
            stopListening()
        } else {
            startListening()
        }
    }

    private fun startListening() {
        listening = true
        startPulse()
        val granted = android.content.pm.PackageManager.PERMISSION_GRANTED ==
            applicationContext.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
        if (!granted) {
            Toast.makeText(applicationContext, "Microphone permission denied", Toast.LENGTH_LONG).show()
            stopListening()
            return
        }
        // Drive the same recognizer path as the main mic button via VoiceRecognizer.
        com.aetheria.aura.VoiceRecognizer(applicationContext).also { vr ->
            vr.onResult = { said ->
                stopListening()
                handleVoiceText(said)
            }
            vr.onError = { msg ->
                stopListening()
                Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                Log.i(TAG, "voice error: $msg")
            }
            vr.start()
        }
    }

    private fun stopListening() {
        listening = false
        stopPulse()
    }

    /** Show the radial quick-ring around the orb. */
    private fun showQuickRing() {
        Toast.makeText(applicationContext, "Quick ring (long-press menu)", Toast.LENGTH_SHORT).show()
        // Minimal: open deck for now; radial fan-out can be layered on top later.
        showDeck()
    }

    /** Route heard/composed text through CommandRouter, then open Eve chat for non-local. */
    private fun handleVoiceText(said: String) {
        Log.i(TAG, "heard: '$said'")
        val routed = CommandRouter.route(said)
        when (routed) {
            is RoutedCommand.Local -> {
                val result = executeLocal(routed)
                Toast.makeText(applicationContext, result, Toast.LENGTH_SHORT).show()
                Log.i(TAG, "orb command: ${routed.kind} '${routed.target}' -> $result")
            }
            RoutedCommand.Chat -> openEveWithPrompt(said)
        }
    }

    private fun executeLocal(local: RoutedCommand.Local): String {
        val pm = packageManager
        return when (local.kind) {
            RoutedCommand.Local.Kind.HOME -> {
                val svc = AuraAccessibilityService.instance
                if (svc == null) "Home failed: accessibility service not running"
                else {
                    svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                    "Home pressed"
                }
            }
            RoutedCommand.Local.Kind.BACK -> {
                val svc = AuraAccessibilityService.instance
                if (svc == null) "Back failed: accessibility service not running"
                else {
                    svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    "Back pressed"
                }
            }
            RoutedCommand.Local.Kind.SCROLL -> {
                val steps = (local.body?.toIntOrNull() ?: 1).coerceIn(1, 100)
                val svc = AuraAccessibilityService.instance
                if (svc == null) "Scroll failed: accessibility service not running"
                else {
                    svc.swipe(local.target, steps)
                    "Scrolled: ${local.target} x$steps step(s)"
                }
            }
            RoutedCommand.Local.Kind.OPEN_APP -> {
                val intent = pm.getLaunchIntentForPackage(local.target)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    applicationContext.startActivity(intent)
                    "Opening ${local.target}"
                } else "I can't find an app called ${local.target}"
            }
            RoutedCommand.Local.Kind.OPEN_URL -> {
                val url = if (local.target.startsWith("http://") || local.target.startsWith("https://"))
                    local.target else "https://${local.target}"
                val intent = Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (pm.resolveActivity(intent, 0) != null) {
                    applicationContext.startActivity(intent)
                    "Opening $url"
                } else "No browser found for: $url"
            }
            else -> "Voice command '${local.kind}' — open Eve to use it"
        }
    }

    private fun openEveWithPrompt(prompt: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
            ?: run {
                Toast.makeText(applicationContext, "Can't open Eve", Toast.LENGTH_SHORT).show()
                return
            }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        intent.putExtra("prompt", prompt)
        applicationContext.startActivity(intent)
    }
}
