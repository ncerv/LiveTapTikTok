package com.ncerv.livetaptiktok

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class TapAccessibilityService : AccessibilityService() {
    companion object {
        const val ACTION_TOGGLE = "com.ncerv.livetaptiktok.TOGGLE"
        private const val TIKTOK_PACKAGE = "com.zhiliaoapp.musically"
    }
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private var running = false
    private var tiktokForeground = false
    private val engine = RustTimingEngine()
    private val toggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            running = intent?.getBooleanExtra("running", false) == true
            if (running) scheduleTap() else handler.removeCallbacks(tapTask)
        }
    }
    private val tapTask = object : Runnable {
        override fun run() {
            if (!running || !tiktokForeground) return
            val x = prefs.getInt("x", 180) + 29
            val y = prefs.getInt("y", 420) + 29
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 35))
                .build()
            dispatchGesture(gesture, null, null)
            val interval = engine.normalizeInterval(prefs.getInt("interval", 60))
            handler.postDelayed(this, interval.toLong())
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        registerReceiver(toggleReceiver, IntentFilter(ACTION_TOGGLE), RECEIVER_NOT_EXPORTED)
        running = prefs.getBoolean("running", false)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val nowTikTok = pkg == TIKTOK_PACKAGE || pkg == "com.ss.android.ugc.trill"
        if (nowTikTok != tiktokForeground) {
            tiktokForeground = nowTikTok
            if (nowTikTok) {
                if (android.provider.Settings.canDrawOverlays(this)) {
                    startService(Intent(this, TapOverlayService::class.java))
                }
                if (running) scheduleTap()
            } else handler.removeCallbacks(tapTask)
        }
    }

    private fun scheduleTap() {
        handler.removeCallbacks(tapTask)
        if (running && tiktokForeground) handler.post(tapTask)
    }
    override fun onInterrupt() { running = false; handler.removeCallbacks(tapTask) }
    override fun onDestroy() {
        handler.removeCallbacks(tapTask)
        try { unregisterReceiver(toggleReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
