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
    private var markerView: TextView? = null
    private lateinit var panelParams: WindowManager.LayoutParams
    private lateinit var markerParams: WindowManager.LayoutParams
    private var stateLabel: TextView? = null
    private var statsLabel: TextView? = null
    private var cpsLabel: TextView? = null
    private var startPauseButton: TextView? = null
    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                TapAccessibilityService.ACTION_STATE -> updateState(
                    intent.getStringExtra("state") ?: "DETENIDO",
                    intent.getIntExtra("completed", 0),
                    intent.getIntExtra("cancelled", 0),
                    intent.getIntExtra("rejected", 0),
                    intent.getIntExtra("cps", currentCps())
                )
                TapAccessibilityService.ACTION_CONFIG -> {
                    val cps = intent.getIntExtra("cps", currentCps()).coerceIn(1, 30)
                    prefs.edit().putInt("cps", cps).apply()
                    updateCps(cps)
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
        val notification: Notification = builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("LiveTap está disponible")
            .setContentText("El marcador y los controles flotantes están activos.")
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
        val width = min(dp(340), max(dp(220), resources.displayMetrics.widthPixels - dp(24)))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF01B2230.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFF7560C5.toInt())
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "LIVETAP  ·  MOVER"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setSingleLine(true)
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(38), 1f))
        val close = makeButton("×", 0xFF6B3542.toInt(), dp(38), dp(36))
        close.setOnClickListener { sendCommand("pause"); stopSelf() }
        header.addView(close)
        header.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var originX = 0
            var originY = 0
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
                        clampPanelPosition(width)
                        try { wm.updateViewLayout(root, panelParams) } catch (_: Exception) { }
                        return true
                    }
                    MotionEvent.ACTION_UP -> return true
                }
                return false
            }
        })
        root.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)))

        stateLabel = TextView(this).apply {
            text = "ACTIVA ACCESIBILIDAD"
            textSize = 13f
            setTextColor(0xFFD4C9FF.toInt())
            setPadding(0, dp(7), 0, dp(3))
            setSingleLine(true)
        }
        root.addView(stateLabel)

        statsLabel = TextView(this).apply {
            text = "OK 0  ·  Cancelados 0  ·  Rechazados 0"
            textSize = 11f
            setTextColor(0xFFBAC4D3.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(statsLabel)

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startPauseButton = makeButton("INICIAR", 0xFF7256D9.toInt(), 0, dp(44)).apply {
            setOnClickListener { toggleRunState() }
        }
        controls.addView(startPauseButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        val stop = makeButton("DETENER", 0xFF803A49.toInt(), 0, dp(44)).apply {
            setOnClickListener { sendCommand("stop") }
        }
        controls.addView(stop, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(8) })
        root.addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))

        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, 0)
        }
        val minus = makeButton("−", 0xFF354052.toInt(), dp(44), dp(40)).apply {
            setOnClickListener { changeCps(-1) }
        }
        speedRow.addView(minus)
        cpsLabel = TextView(this).apply {
            text = currentCps().toString() + " CPS"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setSingleLine(true)
        }
        speedRow.addView(cpsLabel, LinearLayout.LayoutParams(0, dp(40), 1f))
        val plus = makeButton("+", 0xFF354052.toInt(), dp(44), dp(40)).apply {
            setOnClickListener { changeCps(1) }
        }
        speedRow.addView(plus)
        root.addView(speedRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(49)))

        panelView = root
        panelParams = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("panel_x", dp(12)).coerceAtLeast(0)
            y = prefs.getInt("panel_y", dp(110)).coerceAtLeast(0)
        }
        clampPanelPosition(width)
        wm.addView(root, panelParams)
        val initialState = if (!prefs.getBoolean("accessibility_connected", false)) {
            "ACTIVA ACCESIBILIDAD"
        } else {
            when (prefs.getString("session_state", "STOPPED")) {
                "RUNNING" -> "ESPERANDO TIKTOK"
                "PAUSED" -> "PAUSADO"
                else -> "DETENIDO"
            }
        }
        updateState(initialState, 0, 0, 0, currentCps())
    }

    private fun createTargetMarker() {
        val marker = TextView(this).apply {
            text = "TAP"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE66E50D8.toInt())
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(8).toFloat()
        }
        marker.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var originX = 0
            var originY = 0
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
                        markerParams.x = markerParams.x.coerceIn(0, max(0, resources.displayMetrics.widthPixels - dp(60)))
                        markerParams.y = markerParams.y.coerceIn(0, max(0, resources.displayMetrics.heightPixels - dp(60)))
                        try { wm.updateViewLayout(marker, markerParams) } catch (_: Exception) { }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        prefs.edit().putInt("marker_x", markerParams.x).putInt("marker_y", markerParams.y).apply()
                        return true
                    }
                }
                return false
            }
        })
        markerView = marker
        markerParams = WindowManager.LayoutParams(
            dp(60),
            dp(60),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("marker_x", dp(150)).coerceIn(0, max(0, resources.displayMetrics.widthPixels - dp(60)))
            y = prefs.getInt("marker_y", dp(390)).coerceIn(0, max(0, resources.displayMetrics.heightPixels - dp(60)))
        }
        wm.addView(marker, markerParams)
    }

    private fun toggleRunState() {
        when (prefs.getString("session_state", "STOPPED")) {
            "RUNNING" -> sendCommand("pause")
            "PAUSED" -> sendCommand("resume")
            else -> sendCommand("start")
        }
    }

    private fun sendCommand(command: String) {
        if (!prefs.getBoolean("accessibility_connected", false)) {
            stateLabel?.text = "ACTIVA LIVETAP EN ACCESIBILIDAD"
            return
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
        sendBroadcast(Intent(TapAccessibilityService.ACTION_CONFIG).setPackage(packageName).putExtra("cps", cps))
        updateCps(cps)
    }

    private fun updateCps(cps: Int) {
        cpsLabel?.text = cps.toString() + " CPS"
    }

    private fun currentCps() = prefs.getInt("cps", 10).coerceIn(1, 30)

    private fun updateState(state: String, completed: Int, cancelled: Int, rejected: Int, cps: Int) {
        stateLabel?.text = state
        statsLabel?.text = "OK $completed  ·  Cancelados $cancelled  ·  Rechazados $rejected"
        updateCps(cps)
        startPauseButton?.text = when (state) {
            "ACTIVO", "ESPERANDO TIKTOK" -> "PAUSAR"
            "PAUSADO" -> "REANUDAR"
            else -> "INICIAR"
        }
    }

    private fun makeButton(label: String, color: Int, width: Int, height: Int) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 12f
        setTextColor(Color.WHITE)
        setTypeface(null, android.graphics.Typeface.BOLD)
        isClickable = true
        isFocusable = true
        minWidth = width
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(11).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(width, height)
    }

    private fun clampPanelPosition(width: Int) {
        panelParams.x = panelParams.x.coerceIn(0, max(0, resources.displayMetrics.widthPixels - width))
        panelParams.y = panelParams.y.coerceAtLeast(0)
        prefs.edit().putInt("panel_x", panelParams.x).putInt("panel_y", panelParams.y).apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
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
