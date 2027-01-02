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
import android.widget.ScrollView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import android.content.pm.PackageManager
import kotlinx.coroutines.launch
import com.aetheria.aura.CommandRouter
import com.aetheria.aura.RoutedCommand
import com.aetheria.aura.accessibility.AuraAccessibilityService
import com.aetheria.aura.geniex.GenieXInferenceEngine
import com.aetheria.aura.chat.ModelActionParser
import com.aetheria.aura.safety.SafetyLayer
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
        private const val ORB_SIZE = 120          // dp, diameter of the bubble (panel 1)
        private const val ORB_PADDING = 12        // dp, window padding so the glow never clips
        private const val ORB_EDGE = 8            // dp, inset from the right edge
        private const val TOUCH_SLOP = 24f        // px, drag/tap slop (raw touch slop)
        const val IDLE_ALPHA = 0.4f       // collapsed/idle opacity
        const val TOUCH_ALPHA = 1f        // full opacity while touched
        var isRunning: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private var orbView: OrbView? = null
    /** Which WindowManager holds each added view (accessibility service's vs app's). */
    private val viewHosts = HashMap<android.view.View, WindowManager>()
    private lateinit var deckView: FrameLayout
    private var deckParams: WindowManager.LayoutParams? = null
    /** Separate params for the orb window (never reused for deck/ring/dismiss windows). */
    private var orbParams: WindowManager.LayoutParams? = null
    /** Bottom "X" dismiss target shown only while dragging the orb. */
    private var dismissView: FrameLayout? = null
    /** Radial quick-ring window (long-press); separate overlay window. */
    private var ringView: FrameLayout? = null
    private var replyText: TextView? = null
    private var deckJob: Job? = null
    private val deckScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening = false
    private var deckShowing = false
    private var deckEditMode = false
    private var flashlightOn = false

    // Screen state: the orb stops animating while the screen is off.
    private var screenOn: Boolean = true
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    orbView?.stopAnimation()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    orbView?.startAnimation()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        com.aetheria.aura.AuraPrefs.init(this)
        if (!com.aetheria.aura.AuraPrefs.orbEnabled) {
            Log.i(TAG, "orb disabled in prefs; service will not add the orb")
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        // Re-clamp the orb when windows change (covers IME show/hide via the
        // accessibility window events that republish ScreenContextState).
        deckScope.launch {
            com.aetheria.aura.ui.ScreenContextState.current.collect {
                if (orbView?.parent != null) {
                    reclampOrb("accessibility window change")
                }
            }
        }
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
        com.aetheria.aura.AuraPrefs.init(this)
        if (!com.aetheria.aura.AuraPrefs.orbEnabled) {
            Log.i(TAG, "orb disabled in prefs; stopping service instead of adding orb")
            stopSelf()
            return START_NOT_STICKY
        }
        addOrb()
        return START_STICKY
    }

    /** Rotation / fold / display-size change: keep the orb on screen. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        reclampOrb("configuration changed")
    }

    override fun onDestroy() {
        isRunning = false
        deckJob?.cancel()
        removeRing(immediate = true)
        hideDismissTarget()
        removeDeck()
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: IllegalArgumentException) {
            // Not registered (e.g. onCreate never ran).
        }
        orbView?.let { v ->
            v.stopAnimation()
            removeOverlay(v, "orb")
        }
        orbView = null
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
        com.aetheria.aura.AuraPrefs.init(this)
        if (!com.aetheria.aura.AuraPrefs.orbEnabled) {
            Log.i(TAG, "orb disabled in prefs; not adding orb")
            return
        }
        orbView?.let { if (it.parent != null) return }
        val preferredType = dismissOverlayType()
        // Panel 1: fully on screen, right side, 8dp from the edge, center at 50% screen height.
        val dp = resources.displayMetrics.density
        val diameter = (ORB_SIZE * dp).toInt()
        val padPx = (ORB_PADDING * dp).toInt()
        val edgePx = (ORB_EDGE * dp).toInt()
        val display = windowManager.defaultDisplay
        val width = display.width
        val height = display.height
        orbView?.stopAnimation()
        val added = addOverlayWindow(
            "orb",
            preferredType,
            build = { ctx -> OrbView(ctx) },
            buildParams = { type ->
                buildOverlayParams(type).apply {
                    this.width = diameter + 2 * padPx
                    this.height = diameter + 2 * padPx
                    this.x = width - edgePx - diameter - padPx
                    this.y = height / 2 - (diameter + 2 * padPx) / 2
                }
            }
        )
        if (added == null) {
            Log.e(TAG, "orb overlay could not be added; orb will not appear")
            return
        }
        orbView = added.first
        orbParams = added.second
        // Never start on the rail's Edit trigger (Chat102).
        clampOrbOutOfRailEdit(added.second)
        orbView?.let { updateOverlayLayout(it, added.second, "orb rail-edit clamp") }
        orbView?.startAnimation()
        Log.i(TAG, "orb overlay added at (${added.second.x}, ${added.second.y}) size=${added.second.width}")
    }

    /** Drag positioning: absolute window x/y = window start + raw delta (post touch slop). */
    private fun applyOrbDragPosition(x: Int, y: Int) {
        val p = orbParams ?: return
        val v = orbView ?: return
        val display = windowManager.defaultDisplay
        val dm = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        p.x = x.coerceIn(0, (dm.widthPixels - p.width).coerceAtLeast(0))
        p.y = y.coerceIn(0, (dm.heightPixels - p.height).coerceAtLeast(0))
        updateOverlayLayout(v, p, "orb drag")
        updateDismissHover()
    }

    /** The rail's Edit trigger zone, in screen px (window-y), or null when unknown.
     *  The launcher reports it via AuraPrefs (Chat102). */
    private fun railEditZone(): android.graphics.RectF? {
        com.aetheria.aura.AuraPrefs.init(this)
        val top = com.aetheria.aura.AuraPrefs.railEditTopPx
        val bottom = com.aetheria.aura.AuraPrefs.railEditBottomPx
        if (top < 0f || bottom <= top) return null
        // The rail hugs the right edge; only exclude the zone on that side.
        val width = resources.displayMetrics.widthPixels
        return android.graphics.RectF(0f, top, width.toFloat(), bottom)
    }

    /** If [p] (orb window) overlaps the rail Edit zone, move it just above the
     *  zone — or below it when there is no room above. Returns true if moved. */
    private fun clampOrbOutOfRailEdit(p: WindowManager.LayoutParams): Boolean {
        val zone = railEditZone() ?: return false
        val width = resources.displayMetrics.widthPixels
        if (p.x + p.width / 2 < width / 2) return false  // docked left: clear of the rail
        val orbTop = p.y.toFloat()
        val orbBottom = (p.y + p.height).toFloat()
        if (orbBottom <= zone.top || orbTop >= zone.bottom) return false
        val margin = (8 * resources.displayMetrics.density).toInt()
        p.y = (zone.top - p.height - margin).toInt()
        if (p.y < 0) {
            p.y = (zone.bottom + margin).toInt()
        }
        Log.i(TAG, "orb clamped clear of rail Edit trigger -> y=${p.y}")
        return true
    }

    /** Snap the orb flush to whichever horizontal edge is nearer. */
    private fun snapOrbToNearestEdge() {
        val p = orbParams ?: return
        val display = windowManager.defaultDisplay
        val dm = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val edge = if (p.x + p.width / 2 < dm.widthPixels / 2) 0 else (dm.widthPixels - p.width).coerceAtLeast(0)
        p.x = edge
        val moved = clampOrbOutOfRailEdit(p)
        if (moved) {
            val clampedY = p.y.coerceIn(0, (dm.heightPixels - p.height).coerceAtLeast(0))
            p.y = clampedY
        }
        orbView?.let { updateOverlayLayout(it, p, "orb snap") }
        Log.i(TAG, "orb snapped to ${if (edge == 0) "left" else "right"} edge at (${p.x}, ${p.y})")
    }

    /** Keep the orb on screen after rotation / fold / IME show-hide / deck toggle. */
    private fun reclampOrb(reason: String) {
        val p = orbParams ?: return
        val v0 = orbView ?: return
        if (v0.parent == null) return
        val display = windowManager.defaultDisplay
        val dm = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        var usableBottom = dm.heightPixels
        // Fallback: ask the accessibility window list where the IME starts.
        val imeTop = try {
            AuraAccessibilityService.instance?.windows
                ?.filterNotNull()
                ?.firstOrNull {
                    it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
                }?.let { w ->
                    val rect = android.graphics.Rect()
                    w.getBoundsInScreen(rect)
                    rect.top
                }
        } catch (e: Exception) {
            Log.w(TAG, "reclamp: accessibility window list unavailable: ${e.message}")
            null
        }
        if (imeTop != null && imeTop in 1 until dm.heightPixels) {
            usableBottom = minOf(usableBottom, imeTop)
        }
        val before = p.y
        val nx = p.x.coerceIn(0, (dm.widthPixels - p.width).coerceAtLeast(0))
        p.y = p.y.coerceIn(0, (usableBottom - p.height).coerceAtLeast(0))
        // Never rest on the rail's Edit trigger (Chat102).
        clampOrbOutOfRailEdit(p)
        p.y = p.y.coerceIn(0, (usableBottom - p.height).coerceAtLeast(0))
        if (nx != p.x || p.y != before) {
            p.x = nx
            orbView?.let { updateOverlayLayout(it, p, "orb reclamp ($reason)") }
            Log.i(TAG, "orb reclamp ($reason): -> ($nx, ${p.y}) [imeTop=$imeTop, usableBottom=$usableBottom]")
        } else {
            p.x = nx
            Log.i(TAG, "orb reclamp ($reason): already in bounds ($nx, ${p.y}) [imeTop=$imeTop]")
        }
    }

    /** Bottom "X" dismiss target, visible only while dragging the orb. */
    private fun showDismissTarget() {
        if (dismissView != null) return
        val dp = resources.displayMetrics.density
        val preferredType = dismissOverlayType()
        val build: (Context) -> FrameLayout = { hostCtx ->
            val hostDp = hostCtx.resources.displayMetrics.density
            val circlePx = (64f * hostDp).toInt()
            val hostRoot = FrameLayout(hostCtx)
            val x = TextView(hostCtx).apply {
                text = "✕"
                setTextColor(Color.WHITE)
                textSize = 26f
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(Color.argb(200, 20, 24, 32))
                    setStroke((1.5f * hostDp).toInt(), Color.argb(160, 255, 255, 255))
                }
                setTag("dismissCircle")
                isClickable = false
            }
            hostRoot.addView(x, FrameLayout.LayoutParams(circlePx, circlePx).apply { gravity = Gravity.CENTER })
            hostRoot.tag = x
            hostRoot.isClickable = false
            hostRoot
        }
        val added = addOverlayWindow(
            "dismiss target",
            preferredType,
            build = build,
            buildParams = { type ->
                WindowManager.LayoutParams(
                    (96 * dp).toInt(), (96 * dp).toInt(),
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = (56 * dp).toInt()
                }
            }
        )
        if (added != null) {
            dismissView = added.first
        }
    }

    private fun hideDismissTarget() {
        removeOverlay(dismissView, "dismiss target")
        dismissView = null
    }

    /** True while the orb window center is inside the dismiss target's circle. */
    private fun isOverDismissTarget(): Boolean {
        val p = orbParams ?: return false
        val dp = resources.displayMetrics.density
        val display = windowManager.defaultDisplay
        val dm = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        // Dismiss window: 96dp square, bottom|center gravity, y = 56dp from bottom.
        val targetCx = dm.widthPixels / 2f
        val targetCy = dm.heightPixels - (56 * dp) - (48 * dp)
        val orbCx = p.x + p.width / 2f
        val orbCy = p.y + p.height / 2f
        val over = kotlin.math.hypot(orbCx - targetCx, orbCy - targetCy) < 96f * dp
        return over
    }

    private fun updateDismissHover() {
        val root = dismissView ?: return
        val circle = root.tag as? TextView ?: return
        val over = isOverDismissTarget()
        val dp = resources.displayMetrics.density
        circle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(if (over) Color.argb(230, 0, 229, 255) else Color.argb(200, 20, 24, 32))
            setStroke((1.5f * dp).toInt(), if (over) Color.WHITE else Color.argb(160, 255, 255, 255))
        }
        circle.setTextColor(if (over) Color.parseColor("#0B0F14") else Color.WHITE)
    }

    /** Drag-to-X dismiss: persist orbEnabled=false and stop the service. */
    private fun dismissOrbViaDrag() {
        com.aetheria.aura.AuraPrefs.init(this)
        com.aetheria.aura.AuraPrefs.orbEnabled = false
        Log.i(TAG, "orb dismissed via drag-to-X; persisted orbEnabled=false")
        Toast.makeText(applicationContext, "Eve orb hidden — re-enable in Settings or the Eve Orb tile", Toast.LENGTH_LONG).show()
        stopSelf()
    }

    private fun dismissOverlayType(): Int =
        if (canUseAccessibilityOverlay()) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /** The accessibility service's own window manager + context, when bound. */
    private fun accessibilityHost(): Pair<WindowManager, Context>? {
        val svc = AuraAccessibilityService.instance ?: return null
        val wm = AuraAccessibilityService.overlayWindowManager ?: return null
        return wm to svc
    }

    /**
     * Add an overlay window. TYPE_ACCESSIBILITY_OVERLAY must be added through the
     * accessibility service's own WindowManager and context; the application
     * overlay fallback (SYSTEM_ALERT_WINDOW) is used when that fails or is
     * unavailable. Returns the added view and the params used, or null.
     */
    private fun <V : android.view.View> addOverlayWindow(
        label: String,
        preferredType: Int,
        build: (Context) -> V,
        buildParams: (Int) -> WindowManager.LayoutParams
    ): Pair<V, WindowManager.LayoutParams>? {
        fun applicationOverlay(): Pair<V, WindowManager.LayoutParams>? {
            if (!android.provider.Settings.canDrawOverlays(this)) {
                Log.e(TAG, "$label: TYPE_APPLICATION_OVERLAY unavailable (SYSTEM_ALERT_WINDOW not granted)")
                return null
            }
            val view = build(applicationContext)
            val p = buildParams(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            return try {
                windowManager.addView(view, p)
                viewHosts[view] = windowManager
                Log.i(TAG, "$label shown with TYPE_APPLICATION_OVERLAY fallback at (${p.x}, ${p.y})")
                view to p
            } catch (e: Exception) {
                Log.e(TAG, "$label application overlay fallback failed: ${e.message}")
                null
            }
        }
        if (preferredType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
            val host = accessibilityHost()
            if (host != null) {
                val (wm, ctx) = host
                val view = build(ctx)
                val p = buildParams(preferredType)
                return try {
                    wm.addView(view, p)
                    viewHosts[view] = wm
                    Log.i(TAG, "$label shown (type=$preferredType) at (${p.x}, ${p.y})")
                    view to p
                } catch (e: Exception) {
                    Log.e(TAG, "$label addView failed (type=$preferredType): ${e.message}; retrying with TYPE_APPLICATION_OVERLAY")
                    applicationOverlay()
                }
            }
            Log.e(TAG, "$label: accessibility overlay preferred but the service is not connected; using TYPE_APPLICATION_OVERLAY")
            return applicationOverlay()
        }
        val view = build(applicationContext)
        val p = buildParams(preferredType)
        return try {
            windowManager.addView(view, p)
            viewHosts[view] = windowManager
            Log.i(TAG, "$label shown (type=$preferredType) at (${p.x}, ${p.y})")
            view to p
        } catch (e: Exception) {
            Log.e(TAG, "$label addView failed (type=$preferredType): ${e.message}")
            null
        }
    }

    private fun removeOverlay(view: android.view.View?, label: String) {
        if (view == null) return
        if (view.parent != null) try {
            (viewHosts[view] ?: windowManager).removeView(view)
            Log.i(TAG, "$label hidden")
        } catch (_: Exception) {}
        viewHosts.remove(view)
    }

    private fun updateOverlayLayout(view: android.view.View, p: WindowManager.LayoutParams, label: String) {
        try {
            (viewHosts[view] ?: windowManager).updateViewLayout(view, p)
        } catch (e: Exception) {
            Log.e(TAG, "$label updateViewLayout failed: ${e.message}")
        }
    }

    private fun buildOverlayParams(type: Int): WindowManager.LayoutParams {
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
        private var talkRimPaint: Paint? = null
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
        // Live audio feed (Chat102): real mic level / TTS speaking state.
        private var smoothedMic = 0f
        private var smoothedTts = 0f

        private var downX = 0f
        private var downY = 0f
        private var startWinX = 0
        private var startWinY = 0
        private var dragging = false
        private var longPressFired = false
        private val longPress = Runnable {
            if (!dragging && !longPressFired) {
                longPressFired = true
                alpha = TOUCH_ALPHA
                showQuickRing()
                Log.i(TAG, "orb long-press: quick ring opened")
            }
        }

        init {
            alpha = IDLE_ALPHA
            // The clipboard read (Chat102) borrows this window briefly to gain
            // focus — the view must be able to hold it.
            isFocusable = true
            isFocusableInTouchMode = true
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fadeIdle?.let { removeCallbacks(it) }
                        removeCallbacks(longPress)
                        alpha = TOUCH_ALPHA              // 100% while touched
                        downX = event.rawX
                        downY = event.rawY
                        startWinX = orbParams?.x ?: 0
                        startWinY = orbParams?.y ?: 0
                        dragging = false
                        longPressFired = false
                        // No layout update here: taps must stay taps.
                        postDelayed(longPress, 350L)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (!dragging && kotlin.math.hypot(dx, dy) > TOUCH_SLOP) {
                            dragging = true
                            removeCallbacks(longPress)
                            showDismissTarget()
                        }
                        if (dragging) {
                            applyOrbDragPosition(startWinX + dx.toInt(), startWinY + dy.toInt())
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        fadeIdle?.let { removeCallbacks(it) }
                        removeCallbacks(longPress)
                        fadeIdle = Runnable { alpha = IDLE_ALPHA }.also { postDelayed(it, 2000L) }
                        if (dragging) {
                            val overDismiss = isOverDismissTarget()
                            hideDismissTarget()
                            if (overDismiss) {
                                dismissOrbViaDrag()
                            } else {
                                snapOrbToNearestEdge()
                            }
                        } else if (!longPressFired) {
                            val dx = kotlin.math.abs(event.rawX - downX)
                            val dy = kotlin.math.abs(event.rawY - downY)
                            if (dx < TOUCH_SLOP && dy < TOUCH_SLOP) toggleDeck()
                        }
                        dragging = false
                        true
                    }
                    else -> true
                }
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
            val voice = (smoothedMic + smoothedTts).coerceIn(0f, 1f)
            makeRibbonPath(cx, cy, baseR, lobes, amp, phase)
            // Faint translucent fill
            fillPaint.shader = sweepShader
            fillPaint.alpha = (46 + 50 * voice).toInt()
            fillPaint.blendMode = null
            canvas.drawPath(ribbonPath, fillPaint)
            // Glowing outer stroke (additive)
            glowPaint.shader = sweepShader
            glowPaint.alpha = (100 + 155 * voice).toInt()
            glowPaint.blendMode = BlendMode.PLUS
            canvas.drawPath(ribbonPath, glowPaint)
            // Bright additive core stroke
            corePaint.shader = sweepShader
            corePaint.alpha = (235f + 20f * voice).toInt().coerceAtMost(255)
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

            // Chat102: react to the real mic/TTS feed, not just the clock.
            smoothedMic += (com.aetheria.aura.SpeechLevel.micLevel - smoothedMic) * 0.35f
            smoothedTts += ((if (com.aetheria.aura.SpeechLevel.ttsSpeaking) 1f else 0f) - smoothedTts) * 0.18f
            val voice = (smoothedMic + smoothedTts).coerceIn(0f, 1f)

            // Breathing scale 0.97..1.03 (+ up to 0.05 more with voice); shell stays geometrically still otherwise.
            val breath = 1f + (0.03f + 0.05f * voice) * sin((t / 3200f) * 2.0 * PI).toFloat()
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
            // 3b. Spoken pulse (Chat102): a mint rim that breathes while TTS is speaking
            if (smoothedTts > 0.05f) {
                if (talkRimPaint == null) {
                    talkRimPaint = Paint().apply {
                        isAntiAlias = true
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f * dp
                        color = Color.parseColor("#98FFCE")
                    }
                }
                val pulse = 0.5f + 0.5f * sin((t / 160f) * 2.0 * PI).toFloat()
                talkRimPaint!!.alpha = (70 + 150 * smoothedTts * pulse).toInt()
                canvas.drawCircle(cx, cy, radius + (3f + 4f * pulse) * dp, talkRimPaint!!)
            }

            // 4./5. Ribbons — 3 overlapping closed wavy loops at ~75% of the diameter
            val ribbonR = radius * 0.75f
            val amp = ribbonR * (0.24f + 0.22f * voice)          // voice drives ribbon ripple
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

    /**
     * Clipboard read, on request only. Removes FLAG_NOT_FOCUSABLE from the orb
     * window, waits for window focus (1500ms max), reads, then restores the
     * flag in a finally-style path. On timeout the caller is told the read
     * failed; the flag is restored either way.
     */
    private fun readClipboardViaOrbWindow(callback: (String?, String) -> Unit) {
        val p = orbParams ?: run {
            Log.e(TAG, "clipboard read failed: orb window params missing")
            callback(null, "orb window missing")
            return
        }
        val v = orbView ?: run {
            Log.e(TAG, "clipboard read failed: orb view missing")
            callback(null, "orb window missing")
            return
        }
        var restored = false
        fun restore() {
            if (restored) return
            restored = true
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            updateOverlayLayout(v, p, "orb clipboard restore")
            Log.i(TAG, "clipboard read: restored FLAG_NOT_FOCUSABLE")
        }
        fun finish(text: String?, note: String) {
            restore()
            callback(text, note)
        }
        p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        try {
            updateOverlayLayout(v, p, "orb clipboard read")
        } catch (e: Exception) {
            // The flag was already cleared — restore it before bailing out.
            Log.e(TAG, "clipboard read: updateViewLayout threw (${e.message}); restoring flag")
            restore()
            callback(null, "window error: ${e.message}")
            return
        }
        v.requestFocus()
        val handler = Handler(Looper.getMainLooper())
        val startedAt = android.os.SystemClock.uptimeMillis()
        val poll = object : Runnable {
            override fun run() {
                val waited = (android.os.SystemClock.uptimeMillis() - startedAt).toInt()
                when {
                    v.hasWindowFocus() -> {
                        Log.i(TAG, "clipboard read: window focused after ${waited}ms")
                        try {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                            val text = item?.coerceToText(this@FloatingOrbService)?.toString()
                            if (text.isNullOrEmpty()) {
                                finish(null, "clipboard empty")
                            } else {
                                // Never log clipboard contents — length only.
                                Log.i(TAG, "clipboard read ok (${text.length} chars)")
                                finish(text, "ok")
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "clipboard read error: ${e.message}")
                            finish(null, "error: ${e.message}")
                        }
                    }
                    waited >= 1500 -> {
                        Log.w(TAG, "clipboard read failed: timeout after 1500ms without window focus")
                        finish(null, "timeout: orb window never gained focus")
                    }
                    else -> handler.postDelayed(this, 25)
                }
            }
        }
        handler.post(poll)
    }

    /** Read visible screen text via the accessibility dump (code path, no model). */
    private fun readScreenText(): String {
        val svc = AuraAccessibilityService.instance
        if (svc == null) {
            Log.i(TAG, "read screen: accessibility service not running")
            return "Enable Aura's accessibility service in Settings first."
        }
        val dump = svc.dumpScreen()
        if (dump == null) {
            Log.i(TAG, "read screen: dumpScreen returned null")
            return "Screen read failed."
        }
        return try {
            val arr = org.json.JSONArray(dump)
            val texts = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i).optString("text", "")
                if (t.isNotBlank() && texts.none { it.equals(t, true) }) texts.add(t)
                if (texts.size >= 12) break
            }
            Log.i(TAG, "read screen: ${texts.size} text nodes")
            if (texts.isEmpty()) "Nothing readable on screen."
            else "On screen: " + texts.joinToString(" · ")
        } catch (e: Exception) {
            Log.i(TAG, "read screen: parse failed: ${e.message}")
            "Screen read failed: ${e.message}"
        }
    }

    /** Toggle the command deck next to the orb. */
    private fun toggleDeck() {
        if (deckShowing) removeDeck() else showDeck()
    }

    private fun showDeck() {
        if (deckShowing) return
        deckShowing = true
        val dp = resources.displayMetrics.density
        val orbSizePx = (ORB_SIZE * dp).toInt()
        val padPx = (ORB_PADDING * dp).toInt()
        val edgePx = (ORB_EDGE * dp).toInt()
        val display = windowManager.defaultDisplay
        val width = display.width
        // Deck sits to the LEFT of the orb; fit available width, clamp to 180..320dp.
        val availableDp = (width / dp) - ORB_SIZE - 2 * ORB_PADDING - ORB_EDGE - 16f
        val deckWidthDp = availableDp.coerceIn(180f, 320f)
        val preferredType = dismissOverlayType()
        val added = addOverlayWindow(
            "command deck",
            preferredType,
            build = { ctx -> buildDeckView(ctx) },
            buildParams = { type ->
                buildDeckParams(type).apply {
                    this.width = WindowManager.LayoutParams.WRAP_CONTENT
                    this.height = WindowManager.LayoutParams.WRAP_CONTENT
                    this.x = (width - edgePx - orbSizePx - padPx) - ((deckWidthDp + 8) * dp).toInt()
                    y = 0 // gravity supplies CENTER_VERTICAL
                }
            }
        )
        if (added == null) {
            deckShowing = false
            Toast.makeText(applicationContext, "Couldn't open Eve panel — see logs", Toast.LENGTH_LONG).show()
        } else {
            deckView = added.first
            deckParams = added.second
            Log.i(TAG, "command deck shown at (${added.second.x}, ${added.second.y}) widthDp=$deckWidthDp")
        }
        reclampOrb("deck toggle")
    }

    /** Separate focusable window for the deck (so the text field opens the keyboard).
     *  FLAG_NOT_TOUCH_MODAL + FLAG_WATCH_OUTSIDE_TOUCH keep outside taps pass-through. */
    private fun buildDeckParams(type: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
    }

    private fun removeDeck() {
        if (!deckShowing) return
        deckShowing = false
        Log.i(TAG, "command deck hidden")
        deckJob?.cancel()
        replyText = null
        if (::deckView.isInitialized) {
            removeOverlay(deckView, "command deck")
        }
        reclampOrb("deck toggle")
    }

    /** Route deck text exactly like the main chat: code answers for name facts,
     *  CommandRouter for device commands, the NPU model for everything else. */
    private fun handleDeckText(said: String, reply: TextView) {
        deckJob?.cancel()
        val ctx = applicationContext
        fun setReply(text: String) {
            reply.text = text
            Log.i(TAG, "deck reply: '$text'")
        }

        // Name facts / identity — same code answers as the main chat (MainActivity.submit).
        val facts = com.aetheria.aura.chat.UserFacts
        if (facts.isWhoAmIQuestion(said)) { setReply(facts.whoAmI(ctx)); return }
        if (facts.isWhoAreYouQuestion(said)) {
            setReply("I'm Eve, your on-device assistant. I run entirely on this phone's NPU.")
            return
        }
        facts.learnUserName(ctx, said)?.let { setReply(it); return }
        facts.maybeLearnFrom(ctx, said)?.let { setReply(it); return }

        when (val routed = CommandRouter.route(said)) {
            is RoutedCommand.Local -> setReply(runLocalDeck(ctx, said, routed))
            RoutedCommand.Chat -> deckJob = deckScope.launch {
                setReply("Thinking…")
                val textToShow = withContext(Dispatchers.IO) {
                    try {
                        val engine = GenieXInferenceEngine.getInstance(ctx)
                        val r = engine.chat(said) { }
                        val action = ModelActionParser.parse(r.rawText)
                        if (action != null) {
                            val exec = try {
                                action.execute(ctx, ctx.packageManager, SafetyLayer.currentAutonomy)
                            } catch (e: Exception) {
                                com.aetheria.aura.actions.AgentActionResult.Error("Action threw: ${e.message}")
                            }
                            when (exec) {
                                is com.aetheria.aura.actions.AgentActionResult.Success -> exec.message ?: "Done."
                                is com.aetheria.aura.actions.AgentActionResult.Error -> "Action failed: ${exec.reason}"
                                is com.aetheria.aura.actions.AgentActionResult.ConfirmationNeeded ->
                                    "Confirmation required: ${exec.reason}"
                            }
                        } else {
                            ModelActionParser.sanitize(r.rawText, r.text, r.isError)
                        }
                    } catch (t: Throwable) {
                        "Error: ${t.javaClass.simpleName}: ${t.message}"
                    }
                }
                setReply(textToShow)
            }
        }
    }

    /** Local command path of the main chat (CommandRouter.route -> local dispatch),
     *  implemented service-side (CommandRouter.run takes an Activity). */
    private fun runLocalDeck(ctx: Context, rawSaid: String, local: RoutedCommand.Local): String {
        fun launch(intent: Intent): Boolean = try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.i(TAG, "deck launch failed: ${e.message}")
            false
        }
        return when (local.kind) {
            RoutedCommand.Local.Kind.OPEN_APP -> {
                val pm = ctx.packageManager
                val apps = pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
                ).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                val name = local.target
                val hit = apps.firstOrNull { it.first.equals(name, true) }
                    ?: apps.firstOrNull { it.first.startsWith("$name ", true) }
                    ?: apps.firstOrNull { it.first.startsWith(name, true) }
                    ?: apps.firstOrNull { it.first.contains(name, true) }
                    ?: return "I can't find an app called $name"
                if (launch(pm.getLaunchIntentForPackage(hit.second)
                        ?: return "I can't open ${hit.first}")
                ) "Opening ${hit.first}" else "I can't open ${hit.first}"
            }
            RoutedCommand.Local.Kind.OPEN_URL -> {
                val t = local.target
                val isSite = Regex("\\.(com|org|net|gov|edu|io)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
                val url = if (isSite) {
                    t.removePrefix("https://").removePrefix("http://").replace(" ", "").let { "https://$it" }
                } else {
                    "https://www.google.com/search?q=" + android.net.Uri.encode(t)
                }
                if (launch(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))) "Opening $url"
                else "No browser found for: $url"
            }
            // Contact resolution (dialer/SMS) needs an Activity; route through Eve instead.
            RoutedCommand.Local.Kind.CALL,
            RoutedCommand.Local.Kind.SMS -> {
                openEveWithPrompt(rawSaid)
                "Opening Eve to handle this…"
            }
            RoutedCommand.Local.Kind.FLASHLIGHT -> {
                if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    try {
                        val cm = ctx.getSystemService(Context.CAMERA_SERVICE)
                            as android.hardware.camera2.CameraManager
                        val id = cm.cameraIdList.firstOrNull()
                            ?: return "No camera found for the flashlight."
                        cm.setTorchMode(id, local.target == "on")
                        if (local.target == "on") "Flashlight on" else "Flashlight off"
                    } catch (e: Exception) { "Flashlight failed: ${e.message}" }
                } else {
                    "Allow the camera (the torch lives on the camera) — say 'turn on flashlight' again."
                }
            }
            RoutedCommand.Local.Kind.DND -> {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE)
                    as android.app.NotificationManager
                if (!nm.isNotificationPolicyAccessGranted) {
                    launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    return "Grant Eve Do Not Disturb access in Settings, then ask again."
                }
                try {
                    nm.setInterruptionFilter(
                        if (local.target == "on") android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                        else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                    )
                    if (local.target == "on") "Do Not Disturb on" else "Do Not Disturb off"
                } catch (e: Exception) { "Do Not Disturb failed: ${e.message}" }
            }
            RoutedCommand.Local.Kind.VOLUME -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                try {
                    val stream = android.media.AudioManager.STREAM_MUSIC
                    when (local.target.lowercase()) {
                        "up" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_RAISE, 0); "Volume up" }
                        "down" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_LOWER, 0); "Volume down" }
                        "mute" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_MUTE, 0); "Muted" }
                        "unmute" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_UNMUTE, 0); "Unmuted" }
                        else -> "I can only go up, down, mute or unmute."
                    }
                } catch (e: Exception) { "Volume failed: ${e.message}" }
            }
            RoutedCommand.Local.Kind.WIFI -> {
                launch(Intent("android.settings.panel.action.WIFI"))
                "Opened the Wi-Fi panel — Android only lets apps toggle Wi-Fi from here."
            }
            RoutedCommand.Local.Kind.BLUETOOTH -> {
                launch(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                "Opened Bluetooth settings — Android only lets apps toggle Bluetooth from here."
            }
            RoutedCommand.Local.Kind.SHARE -> {
                launch(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, local.target)
                    },
                    "Share"
                ))
                "Share sheet open"
            }
            RoutedCommand.Local.Kind.SCREENSHOT ->
                AuraAccessibilityService.instance?.let {
                    if (it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT))
                        "Screenshot taken — check your gallery."
                    else "Screenshot refused by the system."
                } ?: "Enable Aura's accessibility service in Settings first."
            RoutedCommand.Local.Kind.HOME -> AuraAccessibilityService.instance?.let {
                it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                "Home pressed"
            } ?: "Home failed: accessibility service not running"
            RoutedCommand.Local.Kind.BACK -> AuraAccessibilityService.instance?.let {
                it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                "Back pressed"
            } ?: "Back failed: accessibility service not running"
            RoutedCommand.Local.Kind.SCROLL -> {
                val steps = (local.body?.toIntOrNull() ?: 1).coerceIn(1, 100)
                AuraAccessibilityService.instance?.let {
                    it.swipe(local.target, steps)
                    "Scrolled: ${local.target} x$steps step(s)"
                } ?: "Scroll failed: accessibility service not running"
            }
        }
    }

    /** The command deck buttons. Only working actions — no model guesswork. */
    private data class DeckButton(val id: String, val label: String, val group: String)

    private val deckGroups = listOf("Talk", "Screen", "Navigate", "Toggles")

    private val deckButtons = listOf(
        DeckButton("mic", "Mic", "Talk"),
        DeckButton("clipboard", "Clipboard", "Talk"),
        DeckButton("open_eve", "Open Eve", "Talk"),
        DeckButton("read_screen", "Read screen", "Screen"),
        DeckButton("screenshot", "Screenshot", "Screen"),
        DeckButton("home", "Home", "Navigate"),
        DeckButton("back", "Back", "Navigate"),
        DeckButton("scroll_up", "Scroll up", "Navigate"),
        DeckButton("scroll_down", "Scroll down", "Navigate"),
        DeckButton("flashlight", "Flashlight", "Toggles"),
        DeckButton("volume", "Volume", "Toggles"),
        DeckButton("wifi", "Wi-Fi", "Toggles"),
        DeckButton("bluetooth", "Bluetooth", "Toggles"),
        DeckButton("dnd", "Do Not Disturb", "Toggles"),
    )

    private data class DeckConfig(val order: List<String>, val pinned: Set<String>, val hidden: Set<String>)

    private fun deckConfigFile(): java.io.File = java.io.File(filesDir, "deck_buttons.json")

    private fun loadDeckConfig(): DeckConfig {
        val defaults = deckButtons.map { it.id }
        val file = deckConfigFile()
        if (!file.exists()) return DeckConfig(defaults, emptySet(), emptySet())
        return try {
            val obj = org.json.JSONObject(file.readText())
            val rawOrder = obj.optJSONArray("order")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: defaults
            // Keep known ids in saved order, append any new/missing buttons at the end.
            val known = defaults.toSet()
            val order = (rawOrder.filter { it in known } + defaults.filter { it !in rawOrder }).distinct()
            val pinned = obj.optJSONArray("pinned")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.toSet()
            } ?: emptySet()
            val hidden = obj.optJSONArray("hidden")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.toSet()
            } ?: emptySet()
            DeckConfig(order, pinned, hidden)
        } catch (e: Exception) {
            Log.e(TAG, "deck config load failed, using defaults: ${e.message}")
            DeckConfig(defaults, emptySet(), emptySet())
        }
    }

    private fun saveDeckConfig(cfg: DeckConfig) {
        try {
            val obj = org.json.JSONObject()
            obj.put("order", org.json.JSONArray(cfg.order))
            obj.put("pinned", org.json.JSONArray(cfg.pinned.toList()))
            obj.put("hidden", org.json.JSONArray(cfg.hidden.toList()))
            deckConfigFile().writeText(obj.toString())
            Log.i(TAG, "deck config saved: order=${cfg.order} pinned=${cfg.pinned} hidden=${cfg.hidden}")
        } catch (e: Exception) {
            Log.e(TAG, "deck config save failed: ${e.message}")
        }
    }

    private fun rebuildDeck() {
        removeDeck()
        showDeck()
    }

    /** Build the grouped chip grid (or the edit list) and return the view. */
    private fun buildDeckGroups(
        ctx: Context,
        dp: Float,
        input: EditText,
        reply: TextView
    ): LinearLayout {
        val cfg = loadDeckConfig()
        val orderIndex = cfg.order.withIndex().associate { (i, id) -> id to i }
        fun displayList(group: String?): List<DeckButton> =
            deckButtons
                .filter { group == null || it.group == group }
                .filter { it.id !in cfg.hidden }
                .sortedWith(compareBy({ if (it.id in cfg.pinned) 0 else 1 }, { orderIndex[it.id] ?: Int.MAX_VALUE }))

        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        if (!deckEditMode) {
            deckGroups.forEach { group ->
                val buttons = displayList(group)
                if (buttons.isEmpty()) return@forEach
                val header = TextView(ctx).apply {
                    text = group.uppercase()
                    setTextColor(Color.argb(150, 255, 255, 255))
                    textSize = 10f
                    letterSpacing = 0.12f
                    setPadding((2 * dp).toInt(), (6 * dp).toInt(), 0, (2 * dp).toInt())
                }
                root.addView(header)
                var row: LinearLayout? = null
                buttons.forEachIndexed { i, btn ->
                    if (i % 3 == 0) {
                        row = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT)
                        }.also { root.addView(it) }
                    }
                    val chip = TextView(ctx).apply {
                        text = btn.label
                        setTextColor(Color.argb(245, 255, 255, 255))
                        textSize = 12f
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                            cornerRadius = 16f * dp
                            setColor(Color.argb(28, 255, 255, 255))
                            setStroke(
                                (1 * dp).toInt(),
                                if (btn.id in cfg.pinned) Color.parseColor("#7CE8FF") else Color.argb(90, 255, 255, 255)
                            )
                        }
                        isClickable = true
                        isFocusable = true
                        contentDescription = btn.label
                        setOnClickListener { runDeckQuickAction(btn.id, input, reply) }
                    }
                    row?.addView(chip, LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { setMargins((3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt()) })
                }
            }
            if (displayList(null).isEmpty()) {
                root.addView(TextView(ctx).apply {
                    text = "All buttons hidden — tap Edit to restore them."
                    setTextColor(Color.argb(160, 255, 255, 255))
                    textSize = 12f
                    setPadding((2 * dp).toInt(), (8 * dp).toInt(), (2 * dp).toInt(), (8 * dp).toInt())
                })
            }
            return root
        }

        // ---- Edit mode: reorder / pin / hide ----
        val hint = TextView(ctx).apply {
            text = "◀ ▶ reorder · pin keeps a button first in its group · ✕ hides"
            setTextColor(Color.argb(150, 255, 255, 255))
            textSize = 11f
            setPadding((2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt())
        }
        root.addView(hint)

        fun move(id: String, delta: Int) {
            val order = cfg.order.toMutableList()
            val from = order.indexOf(id)
            val to = (from + delta).coerceIn(0, order.size - 1)
            if (from < 0 || from == to) return
            order.removeAt(from)
            order.add(to, id)
            saveDeckConfig(cfg.copy(order = order))
            rebuildDeck()
        }
        fun togglePin(id: String) {
            saveDeckConfig(cfg.copy(pinned = if (id in cfg.pinned) cfg.pinned - id else cfg.pinned + id))
            rebuildDeck()
        }
        fun hide(id: String) {
            saveDeckConfig(cfg.copy(hidden = cfg.hidden + id, pinned = cfg.pinned - id))
            rebuildDeck()
        }
        fun show(id: String) {
            saveDeckConfig(cfg.copy(hidden = cfg.hidden - id))
            rebuildDeck()
        }
        fun smallBtn(label: String, desc: String, onClick: () -> Unit, tint: Int = Color.argb(230, 255, 255, 255)): TextView =
            TextView(ctx).apply {
                text = label
                setTextColor(tint)
                textSize = 15f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = desc
                setOnClickListener { onClick() }
            }

        displayList(null).forEach { btn ->
            val rowV = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            rowV.addView(smallBtn("◀", "Move earlier", { move(btn.id, -1) }),
                LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
            rowV.addView(smallBtn(if (btn.id in cfg.pinned) "📌" else "▫", "Pin or unpin", { togglePin(btn.id) },
                if (btn.id in cfg.pinned) Color.parseColor("#7CE8FF") else Color.argb(230, 255, 255, 255)),
                LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
            rowV.addView(TextView(ctx).apply {
                text = "${btn.label}  ·  ${btn.group}"
                setTextColor(Color.argb(235, 255, 255, 255))
                textSize = 12.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            rowV.addView(smallBtn("✕", "Hide button", { hide(btn.id) }),
                LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
            rowV.addView(smallBtn("▶", "Move later", { move(btn.id, +1) }),
                LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
            root.addView(rowV)
        }

        val hiddenButtons = deckButtons.filter { it.id in cfg.hidden }
        if (hiddenButtons.isNotEmpty()) {
            root.addView(TextView(ctx).apply {
                text = "HIDDEN"
                setTextColor(Color.argb(150, 255, 255, 255))
                textSize = 10f
                letterSpacing = 0.12f
                setPadding((2 * dp).toInt(), (10 * dp).toInt(), 0, (2 * dp).toInt())
            })
            hiddenButtons.forEach { btn ->
                val rowV = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                rowV.addView(smallBtn("+", "Restore button", { show(btn.id) }, Color.parseColor("#7CE8FF")),
                    LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()))
                rowV.addView(TextView(ctx).apply {
                    text = "${btn.label}  ·  ${btn.group}"
                    setTextColor(Color.argb(180, 255, 255, 255))
                    textSize = 12.5f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                root.addView(rowV)
            }
        }

        root.addView(TextView(ctx).apply {
            text = "Reset deck to defaults"
            setTextColor(Color.argb(160, 255, 255, 255))
            textSize = 12f
            isClickable = true
            isFocusable = true
            setPadding((2 * dp).toInt(), (10 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener {
                deckConfigFile().delete()
                Log.i(TAG, "deck config reset to defaults")
                rebuildDeck()
            }
        })
        return root
    }

    /** Execute one deck quick-action button. Returns the status line for the reply area. */
    private fun runDeckQuickAction(id: String, input: EditText?, reply: TextView?): String {
        val ctx = applicationContext
        fun setReply(msg: String): String {
            reply?.text = msg
            Log.i(TAG, "deck action: $id -> $msg")
            return msg
        }
        fun launch(intent: Intent): Boolean = try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.i(TAG, "deck action: $id launch failed: ${e.message}")
            false
        }
        return when (id) {
            "mic" -> {
                if (input != null && reply != null) {
                    startDeckListening(input, reply)
                    "Listening…"
                } else {
                    listening = true
                    val granted = ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        listening = false
                        Log.i(TAG, "deck action: mic -> RECORD_AUDIO not granted")
                        "Microphone permission denied"
                    } else {
                        startListening()
                        "Listening…"
                    }
                }
            }
            "clipboard" -> {
                if (input == null || reply == null) {
                    setReply("Clipboard read is available from the deck.")
                } else {
                    readClipboardViaOrbWindow { text, note ->
                        // Never log clipboard contents.
                        if (text != null) {
                            reply.post {
                                input.setText(text)
                                input.setSelection(text.length)
                                reply.text = "Pasted ${text.length} chars from clipboard."
                                Log.i(TAG, "deck action: clipboard -> pasted ${text.length} chars")
                            }
                        } else {
                            reply.post { reply.text = "Clipboard read failed: $note" }
                            Log.i(TAG, "deck action: clipboard -> $note")
                        }
                    }
                    "Reading clipboard…"
                }
            }
            "open_eve" -> {
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    ctx.startActivity(launch)
                    setReply("Opening Eve…")
                } else setReply("Can't find Eve's launcher activity.")
            }
            "read_screen" -> setReply(readScreenText())
            "screenshot" -> {
                AuraAccessibilityService.instance?.let {
                    val ok = it.performGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                    setReply(if (ok) "Screenshot taken — check your gallery." else "Screenshot refused by the system.")
                } ?: setReply("Enable Aura's accessibility service in Settings first.")
            }
            "home" -> {
                AuraAccessibilityService.instance?.let {
                    it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                    setReply("Home pressed")
                } ?: setReply("Home failed: accessibility service not running")
            }
            "back" -> {
                AuraAccessibilityService.instance?.let {
                    it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    setReply("Back pressed")
                } ?: setReply("Back failed: accessibility service not running")
            }
            "scroll_up" -> {
                AuraAccessibilityService.instance?.let {
                    it.swipe("up", 1)
                    setReply("Scrolled up")
                } ?: setReply("Scroll failed: accessibility service not running")
            }
            "scroll_down" -> {
                AuraAccessibilityService.instance?.let {
                    it.swipe("down", 1)
                    setReply("Scrolled down")
                } ?: setReply("Scroll failed: accessibility service not running")
            }
            "flashlight" -> {
                if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    try {
                        val cm = ctx.getSystemService(Context.CAMERA_SERVICE)
                            as android.hardware.camera2.CameraManager
                        val cameraId = cm.cameraIdList.firstOrNull()
                            ?: return setReply("No camera found for the flashlight.")
                        flashlightOn = !flashlightOn
                        cm.setTorchMode(cameraId, flashlightOn)
                        setReply(if (flashlightOn) "Flashlight on" else "Flashlight off")
                    } catch (e: Exception) {
                        setReply("Flashlight failed: ${e.message}")
                    }
                } else {
                    setReply("Allow the camera (the torch lives on the camera) — tap Flashlight again after granting.")
                }
            }
            "volume" -> {
                val panel = Intent(android.provider.Settings.Panel.ACTION_VOLUME)
                if (launch(panel)) setReply("Opened the volume panel.")
                else if (launch(Intent(android.provider.Settings.ACTION_SOUND_SETTINGS))) setReply("Opened Sound settings.")
                else setReply("Couldn't open volume settings.")
            }
            "wifi" -> {
                if (launch(Intent(android.provider.Settings.Panel.ACTION_WIFI))) setReply("Opened the Wi-Fi panel.")
                else if (launch(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))) setReply("Opened Wi-Fi settings.")
                else setReply("Couldn't open Wi-Fi settings.")
            }
            "bluetooth" -> {
                if (launch(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))) setReply("Opened Bluetooth settings.")
                else setReply("Couldn't open Bluetooth settings.")
            }
            "dnd" -> {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                if (!nm.isNotificationPolicyAccessGranted) {
                    launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    setReply("Grant Eve Do Not Disturb access in Settings, then tap again.")
                } else {
                    try {
                        val current = nm.currentInterruptionFilter
                        val turnOn = current == android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                        nm.setInterruptionFilter(
                            if (turnOn) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                            else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                        )
                        setReply(if (turnOn) "Do Not Disturb on" else "Do Not Disturb off")
                    } catch (e: Exception) {
                        setReply("Do Not Disturb failed: ${e.message}")
                    }
                }
            }
            else -> setReply("Unknown action: $id")
        }
    }

    /** Glass command deck (panel-1 style): header, groups/edit, reply, input, close. */
    private fun buildDeckView(ctx: Context): FrameLayout {
        val dp = ctx.resources.displayMetrics.density

        val container = FrameLayout(ctx)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setShape(android.graphics.drawable.GradientDrawable.RECTANGLE)
                cornerRadius = 28f * dp
                // Dark frosted glass (panel-1 language), ~11% white rim.
                setColor(Color.argb(224, 11, 15, 20))
                setStroke((1 * dp).toInt(), Color.argb(128, 255, 255, 255))
            }
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            val deckAvailableDp = (resources.displayMetrics.widthPixels / dp) -
                ORB_SIZE - 2 * ORB_PADDING - ORB_EDGE - 16f
            val deckWidthDp = deckAvailableDp.coerceIn(180f, 320f)
            layoutParams = FrameLayout.LayoutParams((deckWidthDp * dp).toInt(), FrameLayout.LayoutParams.WRAP_CONTENT)
        }
        container.addView(card)

        // Reply text (created early: the quick-action chips write into it).
        val reply = TextView(ctx).apply {
            text = if (deckEditMode) "Edit deck buttons" else "Ask Eve…"
            setTextColor(Color.argb(240, 255, 255, 255))
            textSize = 13.5f
            setPadding(0, (8 * dp).toInt(), 0, (10 * dp).toInt())
            maxLines = 4
        }
        replyText = reply

        // Input text (created early for the same reason).
        val input = EditText(ctx).apply {
            hint = "Ask Eve…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(110, 255, 255, 255))
            background = android.graphics.drawable.GradientDrawable().apply {
                setShape(android.graphics.drawable.GradientDrawable.RECTANGLE)
                cornerRadius = 18f * dp
                setColor(Color.argb(28, 255, 255, 255))
                setStroke((1 * dp).toInt(), Color.argb(90, 255, 255, 255))
            }
            setPadding((12 * dp).toInt(), (9 * dp).toInt(), (12 * dp).toInt(), (9 * dp).toInt())
            setSingleLine()
            isFocusable = true
            isFocusableInTouchMode = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                    actionId == android.view.inputmethod.EditorInfo.IME_NULL
                ) {
                    val t = text.toString().trim()
                    if (t.isNotEmpty()) {
                        setText("")
                        handleDeckText(t, reply)
                    }
                    true
                } else false
            }
        }

        // Header: title + Edit/Done toggle + close
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(ctx).apply {
            text = "Eve"
            setTextColor(Color.parseColor("#7CE8FF"))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textSize = 14f
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val editBtn = TextView(ctx).apply {
            text = if (deckEditMode) "Done" else "Edit"
            setTextColor(Color.parseColor("#7CE8FF"))
            textSize = 13f
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            isClickable = true
            isFocusable = true
            contentDescription = if (deckEditMode) "Done editing deck" else "Edit deck buttons"
            setOnClickListener {
                deckEditMode = !deckEditMode
                Log.i(TAG, "deck edit mode: $deckEditMode")
                rebuildDeck()
            }
        }
        header.addView(editBtn)
        val closeBtn = TextView(ctx).apply {
            text = "✕"
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = 18f
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { removeDeck() }
        }
        header.addView(closeBtn)
        card.addView(header)

        // Command groups (or edit list) — scrollable, capped height.
        val groupsScroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (300 * dp).toInt())
        }
        groupsScroll.addView(buildDeckGroups(ctx, dp, input, reply))
        card.addView(groupsScroll)

        // Reply area (scrollable, up to 4 lines)
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (104 * dp).toInt())
        }
        scroll.addView(reply)
        card.addView(scroll)

        // Input — full width (Chat102: it was squeezed to ~24dp between mic/Send).
        val inputRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * dp).toInt()
            }
        }
        card.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Controls row: mic left, Send right — input no longer competes with them.
        val mic = ImageButton(ctx).apply {
            setImageResource(android.R.drawable.ic_input_get)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Speak"
            isFocusable = true
        }
        mic.setOnClickListener { startDeckListening(input, reply) }
        inputRow.addView(mic, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()).apply {
            setMargins(0, 0, (6 * dp).toInt(), 0)
        })
        inputRow.addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
        val send = Button(ctx).apply {
            text = "Send"
            setTextColor(Color.parseColor("#0B0F14"))
            background = android.graphics.drawable.GradientDrawable().apply {
                setShape(android.graphics.drawable.GradientDrawable.RECTANGLE)
                cornerRadius = 18f * dp
                setColor(Color.parseColor("#7CE8FF"))
            }
            setPadding((18 * dp).toInt(), (8 * dp).toInt(), (18 * dp).toInt(), (8 * dp).toInt())
            isFocusable = true
        }
        send.setOnClickListener {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                input.text.clear()
                handleDeckText(t, reply)
            }
        }
        inputRow.addView(send, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        card.addView(inputRow)

        // Tap outside this window (watched via FLAG_WATCH_OUTSIDE_TOUCH) closes the deck.
        container.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                removeDeck()
                true
            } else false
        }
        return container
    }

    /** Mic path for the deck: same VoiceRecognizer as the main app's mic. */
    private fun startDeckListening(input: EditText, reply: TextView) {
        if (listening) return
        listening = true
        reply.text = "Listening…"
        com.aetheria.aura.VoiceRecognizer(applicationContext).also { vr ->
            vr.onResult = { said ->
                listening = false
                reply.text = said
                handleDeckText(said, reply)
            }
            vr.onPartial = { partial -> input.hint = partial }
            vr.onError = { msg ->
                listening = false
                reply.text = msg
                Log.i(TAG, "deck voice error: $msg")
            }
            vr.onListeningChanged = { active ->
                if (!active && listening) {
                    listening = false
                    reply.text = "Didn't catch that."
                }
            }
            vr.start()
        }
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

    /** Radial quick-ring around the orb (long-press): Mic, Read screen, Home, Back.
     *  Separate overlay window, same overlay type as the orb. Never moves the orb. */
    private fun showQuickRing() {
        if (ringView != null) {
            removeRing()
            return
        }
        val dp = resources.displayMetrics.density
        val sizePx = (300 * dp).toInt()
        val btnPx = (76 * dp).toInt()
        val build: (Context) -> FrameLayout = { ctx ->
        val container = FrameLayout(ctx)

        // Dim glass disc behind the buttons.
        val disc = TextView(ctx).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Color.argb(190, 11, 15, 20))
                setStroke((1 * dp).toInt(), Color.argb(90, 255, 255, 255))
            }
            isClickable = false
        }
        container.addView(disc, FrameLayout.LayoutParams((128 * dp).toInt(), (128 * dp).toInt()).apply {
            gravity = Gravity.CENTER
        })

        // Center close button.
        val close = TextView(ctx).apply {
            text = "✕"
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 16f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Close quick ring"
            setOnClickListener { removeRing() }
        }
        container.addView(close, FrameLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()).apply {
            gravity = Gravity.CENTER
        })

        // Four actions at N/E/S/W.
        data class RingAction(val label: String, val glyph: String, val action: () -> Unit)
        val actions = listOf(
            RingAction("Mic", "●") {
                removeRing()
                startListening()
            },
            RingAction("Read", "≡") {
                removeRing()
                val msg = readScreenText()
                Log.i(TAG, "quick ring: read screen -> $msg")
                Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            },
            RingAction("Home", "⌂") {
                removeRing()
                val msg = runDeckQuickAction("home", null, null)
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            },
            RingAction("Back", "←") {
                removeRing()
                val msg = runDeckQuickAction("back", null, null)
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            }
        )
        val angles = listOf(-90.0, 0.0, 90.0, 180.0) // top, right, bottom, left
        val center = sizePx / 2f
        val radius = 96f * dp
        actions.forEachIndexed { i, item ->
            val a = Math.toRadians(angles[i])
            val btn = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(Color.argb(224, 11, 15, 20))
                    setStroke((1 * dp).toInt(), Color.argb(128, 255, 255, 255))
                }
                isClickable = true
                isFocusable = true
                contentDescription = item.label
                setOnClickListener { item.action() }
            }
            val glyph = TextView(ctx).apply {
                text = item.glyph
                setTextColor(Color.parseColor("#7CE8FF"))
                textSize = 18f
                gravity = Gravity.CENTER
            }
            val label = TextView(ctx).apply {
                text = item.label
                setTextColor(Color.argb(230, 255, 255, 255))
                textSize = 9f
                gravity = Gravity.CENTER
            }
            btn.addView(glyph, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            btn.addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            val bx = (center + radius * kotlin.math.cos(a)).toInt() - btnPx / 2
            val by = (center + radius * kotlin.math.sin(a)).toInt() - btnPx / 2
            container.addView(btn, FrameLayout.LayoutParams(btnPx, btnPx).apply {
                leftMargin = bx
                topMargin = by
            })
        }

        container
        }
        val preferredType = dismissOverlayType()
        val orbOp = orbParams
        if (orbOp == null) {
            Log.e(TAG, "quick ring: orb params missing")
            return
        }
        val display = windowManager.defaultDisplay
        val dm = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
        val ocx = orbOp.x + orbOp.width / 2
        val ocy = orbOp.y + orbOp.height / 2
        val added = addOverlayWindow(
            "quick ring",
            preferredType,
            build,
            buildParams = { type ->
                WindowManager.LayoutParams(
                    sizePx, sizePx,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (ocx - sizePx / 2).coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
                    y = (ocy - sizePx / 2).coerceIn(0, (dm.heightPixels - sizePx).coerceAtLeast(0))
                }
            }
        )
        if (added != null) {
            ringView = added.first
        }
    }

    private fun removeRing(immediate: Boolean = false) {
        removeOverlay(ringView, "quick ring")
        ringView = null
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
