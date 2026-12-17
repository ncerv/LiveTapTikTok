package com.ncerv.livetaptiktok

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class TapOverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private var marker: TextView? = null
    private var status: TextView? = null
    private var visible = true
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createOverlay()
    }

    private fun createOverlay() {
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 180)
            y = prefs.getInt("y", 420)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            background = GradientDrawable().apply {
                setColor(0xDD20232A.toInt())
                cornerRadius = 22f
            }
        }
        val dot = TextView(this).apply {
            text = "⊙"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC7C4DFF.toInt())
                setStroke(3, Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(58, 58).apply { gravity = Gravity.CENTER }
        }
        dot.setOnTouchListener(object : android.view.View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            override fun onTouch(v: android.view.View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx=e.rawX; sy=e.rawY; ox=params.x; oy=params.y; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params.x=ox+(e.rawX-sx).toInt(); params.y=oy+(e.rawY-sy).toInt()
                        wm.updateViewLayout(container, params); return true
                    }
                    MotionEvent.ACTION_UP -> {
                        prefs.edit().putInt("x",params.x).putInt("y",params.y).apply()
                        return true
                    }
                }
                return true
            }
        })
        status = TextView(this).apply {
            text = "LISTO"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
        }
        val toggle = TextView(this).apply {
            text = if (prefs.getBoolean("running", false)) "PAUSAR" else "INICIAR"
            setTextColor(Color.WHITE); gravity = Gravity.CENTER; textSize = 14f
            setPadding(12, 10, 12, 10)
            setOnClickListener {
                val running = !prefs.getBoolean("running", false)
                prefs.edit().putBoolean("running", running).apply()
                text = if (running) "PAUSAR" else "INICIAR"
                status?.text = if (running) "ACTIVO" else "PAUSADO"
                sendBroadcast(Intent(TapAccessibilityService.ACTION_TOGGLE).setPackage(packageName)
                    .putExtra("running", running))
            }
        }
        container.addView(dot); container.addView(status); container.addView(toggle)
        panel = container; marker = dot
        wm.addView(container, params)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("visible", true) == false) {
            panel?.visibility = android.view.View.GONE
        } else panel?.visibility = android.view.View.VISIBLE
        return START_STICKY
    }

    override fun onDestroy() {
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
