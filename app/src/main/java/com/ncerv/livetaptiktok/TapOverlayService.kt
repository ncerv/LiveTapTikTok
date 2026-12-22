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
    private var minimizeButton: TextView? = null
    private var receiverRegistered = false
    private var panelExpanded = true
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
        val panelWidth = min(dp(154), max(dp(136), resources.displayMetrics.widthPixels - dp(16)))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(11))
            background = rounded(0xF00D1422.toInt(), dp(19), 0xFF7965E8.toInt())
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragHandle = TextView(this).apply {
            text = "LIVE TAP"
            textSize = 11f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(0xFF34304F.toInt(), dp(10))
        }
        header.addView(dragHandle, LinearLayout.LayoutParams(0, dp(34), 1f))

        minimizeButton = makeButton("−", 0xFF354052.toInt(), dp(30), dp(34)).apply {
            setOnClickListener { setPanelExpanded(!panelExpanded) }
        }
        header.addView(minimizeButton)
        val closeButton = makeButton("×", 0xFF773B49.toInt(), dp(30), dp(34)).apply {
            setOnClickListener {
                sendCommand("stop")
                stopSelf()
            }
        }
        header.addView(closeButton, LinearLayout.LayoutParams(dp(30), dp(34)).apply { leftMargin = dp(4) })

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
        }
        stateLabel = TextView(this).apply {
            text = "ACCESIBILIDAD OFF"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFFE8DFFF.toInt())
            setPadding(0, dp(7), 0, dp(5))
            setSingleLine(true)
            background = rounded(0xFF1D2940.toInt(), dp(10))
        }
        expandedContent?.addView(stateLabel, fullWidth(dp(28)))

        startButton = makeButton("INICIAR", 0xFF765FE5.toInt(), 0, dp(40)).apply {
            setOnClickListener {
                val command = if (prefs.getString("session_state", "STOPPED") == "PAUSED") "resume" else "start"
                sendCommand(command)
            }
        }
        expandedContent?.addView(startButton, fullWidth(dp(40)))

        val pause = makeButton("PAUSAR", 0xFF354052.toInt(), 0, dp(34)).apply {
            setOnClickListener { sendCommand("pause") }
        }
        expandedContent?.addView(pause, fullWidth(dp(34), dp(5)))

        val stop = makeButton("DETENER", 0xFF803B4A.toInt(), 0, dp(34)).apply {
            setOnClickListener { sendCommand("stop") }
        }
        expandedContent?.addView(stop, fullWidth(dp(34), dp(5)))

        val cpsTitle = TextView(this).apply {
            text = "VELOCIDAD"
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(0xFFAAB6C9.toInt())
            setPadding(0, dp(8), 0, dp(2))
        }
        expandedContent?.addView(cpsTitle, fullWidth(dp(20)))

        cpsLabel = TextView(this).apply {
            text = currentCps().toString() + " CPS"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        expandedContent?.addView(cpsLabel, fullWidth(dp(26)))

        val cpsControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        cpsControls.addView(makeButton("−", 0xFF354052.toInt(), 0, dp(32)).apply {
            setOnClickListener { changeCps(-1) }
        }, LinearLayout.LayoutParams(0, dp(32), 1f))
        cpsControls.addView(makeButton("+", 0xFF354052.toInt(), 0, dp(32)).apply {
            setOnClickListener { changeCps(1) }
        }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { leftMargin = dp(4) })
        expandedContent?.addView(cpsControls, fullWidth(dp(34), dp(4)))

        adaptiveButton = makeButton(
            if (prefs.getBoolean("adaptive_enabled", false)) "AUTO ACTIVADO" else "AUTO DESACTIVADO",
            if (prefs.getBoolean("adaptive_enabled", false)) 0xFF246C61.toInt() else 0xFF354052.toInt(),
            0, dp(30)
        ).apply { setOnClickListener { toggleAdaptive() } }
        expandedContent?.addView(adaptiveButton, fullWidth(dp(30), dp(7)))

        statsLabel = TextView(this).apply {
            text = "INTENTOS 0\nANDROID OK 0\nCANCELADOS 0"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFFB9C3D2.toInt())
            setPadding(dp(5), dp(8), dp(5), dp(8))
            background = rounded(0xFF172234.toInt(), dp(11))
        }
        expandedContent?.addView(statsLabel, fullWidth(dp(82), dp(8)))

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

        setPanelExpanded(prefs.getBoolean("panel_expanded", true))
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
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xD97863E8.toInt())
                setStroke(dp(2), Color.WHITE)
            }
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
            "AUTO $lastActiveCps/${min(cps, AdaptiveRateController.MAX_ADAPTIVE_CPS)}"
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
        adaptive: Boolean
    ) {
        stateLabel?.text = when (state) {
            "ESPERANDO TIKTOK" -> "ESPERANDO"
            "ACTIVO" -> "ACTIVO"
            "PAUSADO" -> "PAUSADO"
            "DETENIDO" -> "DETENIDO"
            else -> "ACCESIBILIDAD OFF"
        }
        statsLabel?.text = String.format(
            java.util.Locale.US,
            "INTENTOS %d\nACEPTADOS %d · ANDROID OK %d\nCANCEL %d · RECH %d\nEFECTIVO %.1f CPS\nCALLBACK %d ms · %.1f%%",
            attempted, accepted, completed, cancelled, rejected,
            effectiveCps, averageMs, completionPercent
        )
        updateAdaptiveButton(adaptive)
        if (adaptive) {
            cpsLabel?.text = "AUTO $activeCps/${min(cps, AdaptiveRateController.MAX_ADAPTIVE_CPS)}"
            lastActiveCps = activeCps
        } else {
            updateCps(cps, activeCps)
        }
        startButton?.text = when (state) {
            "PAUSADO" -> "REANUDAR"
            "ACTIVO", "ESPERANDO TIKTOK" -> "INICIAR"
            else -> "INICIAR"
        }
        stateLabel?.setTextColor(when (state) {
            "ACTIVO" -> 0xFF82E2C2.toInt()
            "PAUSADO" -> 0xFFFFC66E.toInt()
            else -> 0xFFE0D8FF.toInt()
        })
        setMarkerPassThrough(state == "ACTIVO" || state == "ESPERANDO TIKTOK")
    }

    private fun makeButton(label: String, color: Int, width: Int, height: Int) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 10f
        setTextColor(Color.WHITE)
        setTypeface(null, android.graphics.Typeface.BOLD)
        isClickable = true
        isFocusable = true
        minWidth = width
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color, darker(color))).apply {
            cornerRadius = dp(11).toFloat()
        }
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
        adaptiveButton?.text = if (enabled) "AUTO ACTIVADO" else "AUTO DESACTIVADO"
        adaptiveButton?.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (enabled) intArrayOf(0xFF287D70.toInt(), 0xFF1B514B.toInt())
            else intArrayOf(0xFF354052.toInt(), 0xFF263247.toInt())
        ).apply { cornerRadius = dp(9).toFloat() }
    }

    private fun darker(color: Int): Int = Color.rgb(
        (Color.red(color) * 0.78f).toInt(),
        (Color.green(color) * 0.78f).toInt(),
        (Color.blue(color) * 0.78f).toInt()
    )

    private fun fullWidth(height: Int, topMargin: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height).apply { this.topMargin = topMargin }

    private fun clampPanelPosition(width: Int) {
        panelParams.x = panelParams.x.coerceIn(0, max(0, resources.displayMetrics.widthPixels - width))
        panelParams.y = panelParams.y.coerceAtLeast(0)
        prefs.edit().putInt("panel_x", panelParams.x).putInt("panel_y", panelParams.y).apply()
    }

    private fun rounded(fill: Int, radius: Int, stroke: Int = fill) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), stroke)
    }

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
