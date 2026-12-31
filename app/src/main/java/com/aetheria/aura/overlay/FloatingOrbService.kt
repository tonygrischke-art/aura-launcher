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
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.SweepGradient
import android.graphics.BlendMode
import android.graphics.Matrix
import android.os.Handler
import android.os.IBinder
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import java.lang.Math.PI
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
import kotlin.math.cos
import kotlin.math.sin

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
        const val ORB_SIZE = 120          // dp, diameter of the bubble (panel 1)
        const val ORB_PADDING = 12        // dp, window padding so the glow never clips
        const val ORB_EDGE = 8            // dp, inset from the right edge
        const val IDLE_ALPHA = 0.4f       // collapsed/idle opacity
        const val TOUCH_ALPHA = 1f        // full opacity while touched
        var isRunning: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private lateinit var orbView: OrbView
    private lateinit var deckView: FrameLayout
    private var deckParams: WindowManager.LayoutParams? = null
    private var params: WindowManager.LayoutParams? = null
    private var listening = false
    private var deckShowing = false

    // Screen state: the orb stops animating while the screen is off.
    private var screenOn: Boolean = true
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    if (::orbView.isInitialized) orbView.stopAnimation()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    if (::orbView.isInitialized) orbView.startAnimation()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        orbView = OrbView(this)
        screenOn = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenStateReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenStateReceiver, filter)
        }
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
        removeDeck()
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: IllegalArgumentException) {
            // Not registered (e.g. onCreate never ran).
        }
        if (::orbView.isInitialized) {
            orbView.stopAnimation()
            if (orbView.parent != null) {
                windowManager.removeView(orbView)
            }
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
        // Panel 1: fully on screen, right side, 8dp from the edge, center at 50% screen height.
        val dp = resources.displayMetrics.density
        val diameter = (ORB_SIZE * dp).toInt()
        val padPx = (ORB_PADDING * dp).toInt()
        val edgePx = (ORB_EDGE * dp).toInt()
        val display = windowManager.defaultDisplay
        val width = display.width
        val height = display.height
        params?.let { p ->
            p.width = diameter + 2 * padPx
            p.height = diameter + 2 * padPx
            p.x = width - edgePx - diameter - padPx
            p.y = height / 2 - (diameter + 2 * padPx) / 2
            orbView.startAnimation()
            windowManager.addView(orbView, p)
            Log.i(TAG, "orb overlay added at (${p.x}, ${p.y}) size=${p.width}")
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

    /**
     * Panel 1 (Chat95): collapsed idle orb — a see-through soap bubble with a living
     * ribbon of light inside. 120dp diameter, breathing 0.97..1.03 over 3.2s, 40% idle
     * opacity (100% while touched, back to 40% 2s after release). No solid fill, no
     * dark core, no icon, no hard shadow. Right side, 8dp from the edge, center at 50%
     * of screen height. No deck, no quick ring (scope: panel 1 only).
     */
    private inner class OrbView(context: Context) : View(context) {
        private val dp = resources.displayMetrics.density
        private val radius = ORB_SIZE / 2f * dp          // 60dp
        private val pad = ORB_PADDING * dp               // 12dp, halo fades out here
        private val dimPx = ((ORB_SIZE + 2 * ORB_PADDING) * dp).toInt()

        // Reused draw objects (nothing allocated per frame except through these).
        private val haloPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        private val shellPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        private val rimPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 1f * dp                        // 1dp white ring ~50%, smooth/even
            color = Color.argb(128, 255, 255, 255)
        }
        private val fillPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        private val glowPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 4f * dp                        // glowing 2-4dp strokes
        }
        private val corePaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 2.2f * dp
        }
        private val bloomPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
        private val bloomMatrix = Matrix()
        private val ribbonPath = Path()
        private var haloShader: RadialGradient? = null
        private var sweepShader: SweepGradient? = null
        private var bloomShader: RadialGradient? = null

        private var animTime = 0f
        private var animating = true
        private val animFrame = Runnable {
            animTime += 16f                              // ~one vsync frame
            invalidate()
        }
        private var fadeIdle: Runnable? = null

        init {
            alpha = IDLE_ALPHA
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fadeIdle?.let { removeCallbacks(it) }
                        alpha = TOUCH_ALPHA              // 100% while touched
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        fadeIdle?.let { removeCallbacks(it) }
                        fadeIdle = Runnable { alpha = IDLE_ALPHA }.also { postDelayed(it, 2000L) }
                    }
                }
                true
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(dimPx, dimPx)
        }

        fun startAnimation() {
            if (animating) return
            animating = true
            removeCallbacks(animFrame)
            invalidate()
        }

        fun stopAnimation() {
            animating = false
            removeCallbacks(animFrame)
            invalidate()
        }

        /** One closed wavy loop: 4-5 soft, uneven lobes (rippling petal outline). */
        private fun makeRibbonPath(cx: Float, cy: Float, baseR: Float, lobes: Int, amp: Float, phase: Float) {
            ribbonPath.reset()
            val steps = 72
            for (i in 0..steps) {
                val theta = i * (2.0 * PI / steps)
                val rT = (baseR + amp * (
                    0.55f * sin(lobes * theta + phase) +
                        0.30f * sin((lobes + 1) * theta + phase * 1.6f) +
                        0.15f * cos((lobes - 1) * theta + phase * 0.7f)
                    )).toFloat()
                val x = (cx + rT * cos(theta)).toFloat()
                val y = (cy + rT * sin(theta)).toFloat()
                if (i == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
            }
            ribbonPath.close()
        }

        private fun drawRibbon(canvas: Canvas, cx: Float, cy: Float, baseR: Float, lobes: Int, amp: Float, phase: Float) {
            makeRibbonPath(cx, cy, baseR, lobes, amp, phase)
            // Faint translucent fill
            fillPaint.shader = sweepShader
            fillPaint.alpha = 46
            fillPaint.blendMode = null
            canvas.drawPath(ribbonPath, fillPaint)
            // Glowing outer stroke (additive)
            glowPaint.shader = sweepShader
            glowPaint.alpha = 100
            glowPaint.blendMode = BlendMode.PLUS
            canvas.drawPath(ribbonPath, glowPaint)
            // Bright additive core stroke
            corePaint.shader = sweepShader
            corePaint.alpha = 235
            corePaint.blendMode = BlendMode.PLUS
            canvas.drawPath(ribbonPath, corePaint)
            fillPaint.shader = null
            glowPaint.shader = null
            corePaint.shader = null
            glowPaint.blendMode = null
            corePaint.blendMode = null
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val t = animTime

            // Breathing scale 0.97..1.03 over 3.2s; the shell stays geometrically still.
            val breath = 1f + 0.03f * sin((t / 3200f) * 2.0 * PI).toFloat()
            canvas.save()
            canvas.scale(breath, breath, cx, cy)

            // 1. Halo — soft pale blue-white glow, fading over the 12dp padding
            if (haloShader == null) {
                haloShader = RadialGradient(
                    cx, cy, radius + pad,
                    intArrayOf(
                        Color.argb(170, 234, 248, 255),
                        Color.argb(64, 214, 236, 252),
                        Color.argb(0, 214, 236, 252)
                    ),
                    floatArrayOf(0f, 0.78f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            haloPaint.shader = haloShader
            canvas.drawCircle(cx, cy, radius + pad, haloPaint)

            // 2. Glass shell — white circle at ~10%
            shellPaint.color = Color.argb(26, 255, 255, 255)
            canvas.drawCircle(cx, cy, radius, shellPaint)

            // 3. Shell rim — 1dp white ring at ~50%
            canvas.drawCircle(cx, cy, radius - 0.5f * dp, rimPaint)

            // 4./5. Ribbons — 3 overlapping closed wavy loops at ~75% of the diameter
            val ribbonR = radius * 0.75f
            val amp = ribbonR * 0.24f
            if (sweepShader == null) {
                // Sweep clockwise from 3 o'clock: right magenta -> bottom aqua/cyan ->
                // lower-left mint -> left aqua -> top violet -> upper-right magenta-pink.
                sweepShader = SweepGradient(
                    cx, cy,
                    intArrayOf(
                        Color.parseColor("#FF4DC4"),
                        Color.parseColor("#F06292"),
                        Color.parseColor("#00E5FF"),
                        Color.parseColor("#98FFCE"),
                        Color.parseColor("#40E0D0"),
                        Color.parseColor("#5AD0FF"),
                        Color.parseColor("#B388FF"),
                        Color.parseColor("#FF4DC4"),
                        Color.parseColor("#FF4DC4")
                    ),
                    floatArrayOf(0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f)
                )
            }
            // Ripple speeds: A 4.2s forward, B 6.4s REVERSED, C 5.3s forward. Phases offset so they weave.
            val phaseA = (t / 4200f) * 2f * PI.toFloat()
            val phaseB = (-t / 6400f) * 2f * PI.toFloat()
            val phaseC = (t / 5300f) * 2f * PI.toFloat() + 2.094f
            drawRibbon(canvas, cx, cy, ribbonR, 5, amp, phaseA)
            drawRibbon(canvas, cx, cy, ribbonR, 4, amp, phaseB)
            drawRibbon(canvas, cx, cy, ribbonR, 5, amp, phaseC)

            // 6. Edge light — white bloom where the ribbons cross
            if (bloomShader == null) {
                bloomShader = RadialGradient(
                    0f, 0f, 10f * dp,
                    intArrayOf(Color.argb(210, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                    floatArrayOf(0f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            bloomPaint.shader = bloomShader
            bloomPaint.blendMode = BlendMode.PLUS
            for (k in 0..2) {
                val theta = (k * 2.0944f + (t / 2600f) * 6.2832f) % 6.2832f
                val bx = cx + ribbonR * 0.75f * cos(theta)
                val by = cy + ribbonR * 0.75f * sin(theta)
                bloomMatrix.setTranslate(bx, by)
                bloomShader?.setLocalMatrix(bloomMatrix)
                canvas.drawCircle(bx, by, 10f * dp, bloomPaint)
            }
            bloomPaint.blendMode = null

            // 7. Center stays nearly clear — nothing drawn there.
            canvas.restore()

            if (animating && this@FloatingOrbService.screenOn) {
                removeCallbacks(animFrame)
                postOnAnimation(animFrame)
            }
        }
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
