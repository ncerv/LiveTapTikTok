package com.ncerv.livetaptiktok

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

class TapOverlayService : Service() {
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private lateinit var wm: WindowManager
    private var panelView: LinearLayout? = null
    private var expandedContent: LinearLayout? = null
    private var markerView: TextView? = null
    private lateinit var panelParams: WindowManager.LayoutParams
    private lateinit var markerParams: WindowManager.LayoutParams
    private var stateLabel: TextView? = null
    private var statsLabel: TextView? = null
    private var cpsLabel: TextView? = null
    private var adaptiveButton: TextView? = null
    private var startButton: TextView? = null
    private var compactRunButton: TextView? = null
    private var minimizeButton: TextView? = null
    private var panelStateDot: View? = null
    private var receiverRegistered = false
    private var panelExpanded = false
    private var markerPassThrough = false
    private var lastActiveCps = 0

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                TapAccessibilityService.ACTION_STATE -> {
                    val state = intent.getStringExtra("state") ?: "DETENIDO"
                    updateState(
                        state = state,
                        attempted = intent.getIntExtra("attempted", 0),
                        accepted = intent.getIntExtra("accepted", intent.getIntExtra("sent", 0)),
                        completed = intent.getIntExtra("completed", 0),
                        cancelled = intent.getIntExtra("cancelled", 0),
                        rejected = intent.getIntExtra("rejected", 0),
                        cps = intent.getIntExtra("cps", currentCps()),
                        activeCps = intent.getIntExtra("active_cps", currentCps()),
                        effectiveCps = intent.getFloatExtra("effective_cps", 0f),
                        averageMs = intent.getLongExtra("average_gesture_ms", 0L),
                        completionPercent = intent.getFloatExtra("completion_percent", 0f),
                        averageGapMs = intent.getLongExtra("average_completion_gap_ms", 0L),
                        maxGapMs = intent.getLongExtra("max_completion_gap_ms", 0L),
                        adaptive = intent.getBooleanExtra("adaptive_enabled", false)
                    )
                }
                TapAccessibilityService.ACTION_CONFIG -> {
                    val cps = intent.getIntExtra("cps", currentCps()).coerceIn(1, 30)
                    val adaptive = intent.getBooleanExtra("adaptive", prefs.getBoolean("adaptive_enabled", false))
                    prefs.edit().putInt("cps", cps).putBoolean("adaptive_enabled", adaptive).apply()
                    updateCps(cps)
                    updateAdaptiveButton(adaptive)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForegroundService()
        registerStateReceiver()
        createPanel()
        createTargetMarker()
    }

    private fun startAsForegroundService() {
        val channelId = "livetap_overlay"
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Controles de LiveTap", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("LiveTap está disponible")
            .setContentText("Controles compactos y marcador flotante activos.")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun registerStateReceiver() {
        val filter = IntentFilter().apply {
            addAction(TapAccessibilityService.ACTION_STATE)
            addAction(TapAccessibilityService.ACTION_CONFIG)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun createPanel() {
        val panelWidth = min(dp(118), max(dp(112), resources.displayMetrics.widthPixels - dp(16)))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = rounded(GlassPalette.SURFACE, dp(13), GlassPalette.EDGE)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragHandle = TextView(this).apply {
            text = "LT"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(GlassPalette.ACCENT)
            setTypeface(null, android.graphics.Typeface.BOLD)
            letterSpacing = 0.08f
        }
        header.addView(dragHandle, LinearLayout.LayoutParams(0, dp(28), 1f))

        val initialState = prefs.getString("session_state", "STOPPED")
        val initialDot = when (initialState) {
            "RUNNING" -> GlassPalette.ACTIVE
            "PAUSED" -> GlassPalette.PAUSED
            else -> GlassPalette.MUTED
        }
        panelStateDot = View(this).apply {
            background = PixelArtDrawable(initialDot, GlassPalette.EDGE, GlassPalette.SHADOW, dp(2))
            contentDescription = "Indicador de estado del panel"
        }
        header.addView(panelStateDot, LinearLayout.LayoutParams(dp(6), dp(6)).apply {
            rightMargin = dp(5)
        })

        compactRunButton = makeButton("▶", GlassPalette.ACCENT, dp(23), dp(27)).apply {
            setOnClickListener { toggleRunState() }
        }
        header.addView(compactRunButton)

        minimizeButton = makeButton("+", GlassPalette.SURFACE_RAISED, dp(23), dp(27)).apply {
            setOnClickListener { setPanelExpanded(!panelExpanded) }
        }
        header.addView(minimizeButton, LinearLayout.LayoutParams(dp(23), dp(27)).apply {
            leftMargin = dp(3)
        })

        val closeButton = makeButton("×", GlassPalette.SURFACE_RAISED, dp(23), dp(27)).apply {
            setOnClickListener {
                sendCommand("stop")
                stopSelf()
            }
        }
        header.addView(closeButton, LinearLayout.LayoutParams(dp(23), dp(27)).apply {
            leftMargin = dp(3)
        })

        dragHandle.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var originX = 0
            private var originY = 0

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        originX = panelParams.x
                        originY = panelParams.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        panelParams.x = originX + (event.rawX - downX).toInt()
                        panelParams.y = originY + (event.rawY - downY).toInt()
                        clampPanelPosition(panelWidth)
                        try { wm.updateViewLayout(root, panelParams) } catch (_: Exception) { }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
        root.addView(header)

        expandedContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, 0)
        }
        stateLabel = TextView(this).apply {
            text = "DETENIDO"
            textSize = 8f
            gravity = Gravity.CENTER
            setTextColor(GlassPalette.MUTED)
            letterSpacing = 0.06f
            setSingleLine(true)
            setPadding(0, dp(3), 0, dp(5))
        }
        expandedContent?.addView(stateLabel, fullWidth(dp(20)))

        startButton = makeButton("INICIAR", GlassPalette.ACCENT, 0, dp(32)).apply {
            setOnClickListener { toggleRunState() }
        }
        expandedContent?.addView(startButton, fullWidth(dp(32)))

        val cpsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(2))
        }
        cpsRow.addView(makeButton("−", GlassPalette.SURFACE_RAISED, dp(28), dp(27)).apply {
            setOnClickListener { changeCps(-1) }
        }, LinearLayout.LayoutParams(dp(28), dp(27)))
        cpsLabel = TextView(this).apply {
            text = currentCps().toString() + " CPS"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(GlassPalette.PAPER)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        cpsRow.addView(cpsLabel, LinearLayout.LayoutParams(0, dp(27), 1f))
        cpsRow.addView(makeButton("+", GlassPalette.SURFACE_RAISED, dp(28), dp(27)).apply {
            setOnClickListener { changeCps(1) }
        }, LinearLayout.LayoutParams(dp(28), dp(27)))
        expandedContent?.addView(cpsRow)

        adaptiveButton = makeButton(
            if (prefs.getBoolean("adaptive_enabled", false)) "AUTO ON" else "AUTO OFF",
            if (prefs.getBoolean("adaptive_enabled", false)) GlassPalette.ACCENT else GlassPalette.SURFACE_RAISED,
            0, dp(26)
        ).apply { setOnClickListener { toggleAdaptive() } }
        expandedContent?.addView(adaptiveButton, fullWidth(dp(26)).apply {
            topMargin = dp(4)
        })

        val controlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controlRow.addView(makeButton("PAUSA", GlassPalette.SURFACE_RAISED, 0, dp(27)).apply {
            setOnClickListener { sendCommand("pause") }
        }, LinearLayout.LayoutParams(0, dp(27), 1f))
        controlRow.addView(makeButton("STOP", GlassPalette.ACCENT_DARK, 0, dp(27)).apply {
            setOnClickListener { sendCommand("stop") }
        }, LinearLayout.LayoutParams(0, dp(27), 1f).apply { leftMargin = dp(4) })
        expandedContent?.addView(controlRow, fullWidth(dp(27)).apply { topMargin = dp(4) })

        statsLabel = TextView(this).apply {
            text = "ANDROID OK 0\n0.0 CPS · GAP 0/0 ms"
            textSize = 8f
            gravity = Gravity.CENTER
            setTextColor(GlassPalette.MUTED)
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(2), dp(7), dp(2), dp(2))
            maxLines = 2
        }
        expandedContent?.addView(statsLabel, fullWidth(dp(34)).apply { topMargin = dp(3) })

        root.addView(expandedContent)
        panelView = root
        panelParams = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("panel_x", dp(8)).coerceIn(0, max(0, resources.displayMetrics.widthPixels - panelWidth))
            y = prefs.getInt("panel_y", dp(130)).coerceAtLeast(0)
        }
        clampPanelPosition(panelWidth)
        wm.addView(root, panelParams)

        if (!prefs.getBoolean("compact_panel_migrated", false)) {
            prefs.edit().putBoolean("panel_expanded", false)
                .putBoolean("compact_panel_migrated", true).apply()
        }
        setPanelExpanded(prefs.getBoolean("panel_expanded", false))
    }

    private fun setPanelExpanded(expanded: Boolean) {
        panelExpanded = expanded
        expandedContent?.visibility = if (expanded) View.VISIBLE else View.GONE
        minimizeButton?.text = if (expanded) "−" else "+"
        prefs.edit().putBoolean("panel_expanded", expanded).apply()
        panelView?.let { try { wm.updateViewLayout(it, panelParams) } catch (_: Exception) { } }
    }

    private fun createTargetMarker() {
        val marker = TextView(this).apply {
            text = "TAP"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(GlassPalette.INK)
            setTypeface(android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD))
            background = PixelArtDrawable(
                GlassPalette.MARKER_FILL,
                GlassPalette.EDGE,
                GlassPalette.SHADOW,
                dp(4)
            )
            elevation = dp(8).toFloat()
            contentDescription = "Punto de toque; arrástralo cuando el autoclicker esté pausado"
        }

        marker.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var originX = 0
            private var originY = 0

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        originX = markerParams.x
                        originY = markerParams.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        markerParams.x = originX + (event.rawX - downX).toInt()
                        markerParams.y = originY + (event.rawY - downY).toInt()
                        clampMarkerPosition()
                        try {
                            wm.updateViewLayout(marker, markerParams)
                            marker.post { persistMarkerScreenPosition(marker) }
                        } catch (_: Exception) { }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        prefs.edit().putInt("marker_x", markerParams.x).putInt("marker_y", markerParams.y).apply()
                        persistMarkerScreenPosition(marker)
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })

        markerView = marker
        val isRunning = prefs.getString("session_state", "STOPPED") == "RUNNING" &&
            prefs.getBoolean("accessibility_connected", false)
        markerPassThrough = isRunning
        val markerFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            if (isRunning) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0

        markerParams = WindowManager.LayoutParams(
            dp(52),
            dp(52),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            markerFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("marker_x", dp(150)).coerceIn(0, max(0, resources.displayMetrics.widthPixels - dp(52)))
            y = prefs.getInt("marker_y", dp(390)).coerceIn(0, max(0, resources.displayMetrics.heightPixels - dp(52)))
            // Android 12+ limits touch pass-through through obscuring overlays; keep the
            // non-touchable active target below the platform's default 0.8 opacity threshold.
            alpha = 0.72f
        }
        wm.addView(marker, markerParams)
        marker.post { persistMarkerScreenPosition(marker) }
    }

    private fun persistMarkerScreenPosition(marker: View) {
        val location = IntArray(2)
        marker.getLocationOnScreen(location)
        val center = TapCoordinates.center(location[0], location[1], marker.width, marker.height)
        prefs.edit()
            .putInt("marker_center_x", center.x)
            .putInt("marker_center_y", center.y)
            .apply()
    }

    private fun setMarkerPassThrough(passThrough: Boolean) {
        if (!::markerParams.isInitialized || markerPassThrough == passThrough) return
        markerPassThrough = passThrough
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (passThrough) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        markerParams.flags = flags
        markerView?.let {
            try { wm.updateViewLayout(it, markerParams) } catch (_: Exception) { }
        }
        markerView?.post { markerView?.let(::persistMarkerScreenPosition) }
    }

    private fun markerOverlapsPanel(): Boolean {
        val marker = markerView ?: return false
        val panel = panelView ?: return false
        val markerLocation = IntArray(2)
        val panelLocation = IntArray(2)
        marker.getLocationOnScreen(markerLocation)
        panel.getLocationOnScreen(panelLocation)
        val center = TapCoordinates.center(markerLocation[0], markerLocation[1], marker.width, marker.height)
        return TapCoordinates.contains(
            center.x,
            center.y,
            panelLocation[0],
            panelLocation[1],
            panel.width,
            panel.height
        )
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::markerParams.isInitialized) {
            clampMarkerPosition()
            markerView?.let {
                try { wm.updateViewLayout(it, markerParams) } catch (_: Exception) { }
                it.post { persistMarkerScreenPosition(it) }
            }
        }
        if (::panelParams.isInitialized && panelView != null) {
            clampPanelPosition(panelParams.width)
            try { wm.updateViewLayout(panelView, panelParams) } catch (_: Exception) { }
        }
    }

    private fun clampMarkerPosition() {
        markerParams.x = markerParams.x.coerceIn(0, max(0, resources.displayMetrics.widthPixels - dp(52)))
        markerParams.y = markerParams.y.coerceIn(0, max(0, resources.displayMetrics.heightPixels - dp(52)))
    }

    private fun toggleRunState() {
        when (prefs.getString("session_state", "STOPPED")) {
            "RUNNING" -> sendCommand("pause")
            "PAUSED" -> sendCommand("resume")
            else -> sendCommand("start")
        }
    }

    private fun sendCommand(command: String) {
        if (command == "start" || command == "resume") {
            if (!prefs.getBoolean("accessibility_connected", false)) {
                setMarkerPassThrough(false)
                stateLabel?.text = "ACCESIBILIDAD OFF"
                return
            }
            if (markerOverlapsPanel()) {
                setMarkerPassThrough(false)
                stateLabel?.text = "MUEVE TAP FUERA DEL PANEL"
                return
            }
            // Change the overlay to touch-through before AccessibilityService schedules
            // its first synthetic gesture.
            setMarkerPassThrough(true)
        } else if (command == "pause" || command == "stop") {
            setMarkerPassThrough(false)
        }

        sendBroadcast(
            Intent(TapAccessibilityService.ACTION_CONTROL)
                .setPackage(packageName)
                .putExtra("command", command)
        )
    }

    private fun changeCps(amount: Int) {
        val cps = (currentCps() + amount).coerceIn(1, 30)
        prefs.edit().putInt("cps", cps).apply()
        sendBroadcast(
            Intent(TapAccessibilityService.ACTION_CONFIG)
                .setPackage(packageName)
                .putExtra("cps", cps)
                .putExtra("adaptive", prefs.getBoolean("adaptive_enabled", false))
        )
        updateCps(cps)
    }

    private fun updateCps(cps: Int, activeCps: Int = lastActiveCps.takeIf { it > 0 } ?: cps) {
        lastActiveCps = activeCps.coerceIn(1, 30)
        cpsLabel?.text = if (prefs.getBoolean("adaptive_enabled", false)) {
            "AUTO $lastActiveCps/${min(cps, RustTapEngine.MAX_ADAPTIVE_CPS)}"
        } else {
            "$cps CPS"
        }
    }

    private fun currentCps() = prefs.getInt("cps", 10).coerceIn(1, 30)

    private fun updateState(
        state: String,
        attempted: Int,
        accepted: Int,
        completed: Int,
        cancelled: Int,
        rejected: Int,
        cps: Int,
        activeCps: Int,
        effectiveCps: Float,
        averageMs: Long,
        completionPercent: Float,
        averageGapMs: Long,
        maxGapMs: Long,
        adaptive: Boolean
    ) {
        stateLabel?.text = when (state) {
            "ACTIVO GLOBAL" -> "GLOBAL / ACTIVO"
            "PAUSADO" -> "PAUSADO"
            "DETENIDO" -> "DETENIDO"
            else -> "ACCESIBILIDAD OFF"
        }
        val stateColor = when (state) {
            "ACTIVO GLOBAL" -> GlassPalette.ACTIVE
            "PAUSADO" -> GlassPalette.PAUSED
            else -> GlassPalette.MUTED
        }
        stateLabel?.setTextColor(stateColor)
        panelStateDot?.background = PixelArtDrawable(
            stateColor, GlassPalette.EDGE, GlassPalette.SHADOW, dp(2)
        )
        statsLabel?.text = String.format(
            java.util.Locale.US,
            "ANDROID OK %d\n%.1f CPS · GAP %d/%d ms",
            completed, effectiveCps, averageGapMs, maxGapMs
        )
        updateAdaptiveButton(adaptive)
        lastActiveCps = activeCps
        cpsLabel?.text = if (adaptive) {
            "A $activeCps/${cps.coerceAtMost(RustTapEngine.MAX_ADAPTIVE_CPS)}"
        } else {
            "$cps CPS"
        }
        startButton?.text = when (state) {
            "PAUSADO" -> "REANUDAR"
            "ACTIVO GLOBAL" -> "PAUSAR"
            else -> "INICIAR"
        }
        compactRunButton?.text = if (state == "ACTIVO GLOBAL") "Ⅱ" else "▶"
        setMarkerPassThrough(state == "ACTIVO GLOBAL")
    }

    private fun makeButton(label: String, color: Int, width: Int, height: Int) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 9f
        letterSpacing = 0.02f
        setTextColor(if (Color.luminance(color) >= 0.40f) GlassPalette.INK else GlassPalette.PAPER)
        typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        isClickable = true
        isFocusable = true
        minWidth = width
        background = GlassButtonStyle.create(color, dp(3))
        setPadding(dp(3), 0, dp(3), 0)
        layoutParams = LinearLayout.LayoutParams(width, height)
    }

    private fun toggleAdaptive() {
        val enabled = !prefs.getBoolean("adaptive_enabled", false)
        prefs.edit().putBoolean("adaptive_enabled", enabled).apply()
        sendBroadcast(
            Intent(TapAccessibilityService.ACTION_CONFIG)
                .setPackage(packageName)
                .putExtra("cps", currentCps())
                .putExtra("adaptive", enabled)
        )
        updateAdaptiveButton(enabled)
        updateCps(currentCps())
    }

    private fun updateAdaptiveButton(enabled: Boolean) {
        adaptiveButton?.text = if (enabled) "AUTO ON" else "AUTO OFF"
        adaptiveButton?.setTextColor(if (enabled) GlassPalette.INK else GlassPalette.MUTED)
        adaptiveButton?.background = rounded(
            if (enabled) GlassPalette.ACCENT else GlassPalette.SURFACE_RAISED, dp(7)
        )
    }

    private fun fullWidth(height: Int, topMargin: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height).apply { this.topMargin = topMargin }

    private fun clampPanelPosition(width: Int) {
        panelParams.x = panelParams.x.coerceIn(0, max(0, resources.displayMetrics.widthPixels - width))
        panelParams.y = panelParams.y.coerceAtLeast(0)
        prefs.edit().putInt("panel_x", panelParams.x).putInt("panel_y", panelParams.y).apply()
    }

    private fun rounded(fill: Int, radius: Int, stroke: Int = fill) =
        GlassButtonStyle.create(fill, dp(3))

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        sendCommand("stop")
        if (receiverRegistered) {
            try { unregisterReceiver(stateReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        panelView?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        markerView?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        panelView = null
        markerView = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val NOTIFICATION_ID = 7104
    }
}
