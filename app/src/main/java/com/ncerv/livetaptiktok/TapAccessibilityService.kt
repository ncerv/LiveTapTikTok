package com.ncerv.livetaptiktok

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlin.math.max

class TapAccessibilityService : AccessibilityService() {
    companion object {
        const val ACTION_CONTROL = "com.ncerv.livetaptiktok.CONTROL"
        const val ACTION_CONFIG = "com.ncerv.livetaptiktok.CONFIG"
        const val ACTION_STATE = "com.ncerv.livetaptiktok.STATE"
        private const val TIKTOK_PACKAGE = "com.zhiliaoapp.musically"
        private const val TIKTOK_ALT_PACKAGE = "com.ss.android.ugc.trill"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private val timingEngine = RustTimingEngine()

    private var sessionState = "STOPPED"
    private var tiktokForeground = false
    private var gestureInFlight = false
    private var nextTapDue = 0L

    // These represent separate Android-side facts, not TikTok likes.
    private var sentCount = 0
    private var completedCount = 0
    private var cancelledCount = 0
    private var rejectedCount = 0
    private var receiverRegistered = false

    private val tapTask = Runnable { dispatchNextTap() }

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_CONTROL -> handleCommand(intent.getStringExtra("command") ?: return)
                ACTION_CONFIG -> {
                    val cps = intent.getIntExtra("cps", prefs.getInt("cps", 10)).coerceIn(1, 30)
                    prefs.edit().putInt("cps", cps).apply()
                    nextTapDue = SystemClock.uptimeMillis()
                    handler.removeCallbacks(tapTask)
                    scheduleNextTap()
                    publishState()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val filter = IntentFilter().apply {
            addAction(ACTION_CONTROL)
            addAction(ACTION_CONFIG)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(commandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(commandReceiver, filter)
        }
        receiverRegistered = true
        prefs.edit().putBoolean("accessibility_connected", true).apply()
        sessionState = prefs.getString("session_state", "STOPPED") ?: "STOPPED"
        publishState()
    }

    private fun handleCommand(command: String) {
        when (command) {
            "start" -> {
                if (sessionState == "STOPPED") resetCounters()
                sessionState = "RUNNING"
                // Give the overlay time to switch the target window to touch-through mode.
                nextTapDue = SystemClock.uptimeMillis() + 120L
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                scheduleNextTap()
            }
            "pause" -> {
                sessionState = "PAUSED"
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                nextTapDue = 0L
            }
            "resume" -> {
                sessionState = "RUNNING"
                prefs.edit().putString("session_state", sessionState).apply()
                nextTapDue = SystemClock.uptimeMillis()
                handler.removeCallbacks(tapTask)
                scheduleNextTap()
            }
            "stop" -> {
                sessionState = "STOPPED"
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                nextTapDue = 0L
            }
        }
        publishState()
    }

    private fun resetCounters() {
        sentCount = 0
        completedCount = 0
        cancelledCount = 0
        rejectedCount = 0
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        val observedPackage = event.packageName?.toString() ?: return
        val isTikTok = observedPackage == TIKTOK_PACKAGE || observedPackage == TIKTOK_ALT_PACKAGE
        if (isTikTok != tiktokForeground) {
            tiktokForeground = isTikTok
            handler.removeCallbacks(tapTask)
            nextTapDue = SystemClock.uptimeMillis()
            if (tiktokForeground && sessionState == "RUNNING") scheduleNextTap()
            publishState()
        }
    }

    private fun scheduleNextTap() {
        if (sessionState != "RUNNING" || !tiktokForeground || gestureInFlight) return
        val interval = timingEngine.intervalForCps(prefs.getInt("cps", 10))
        val now = SystemClock.uptimeMillis()
        if (nextTapDue == 0L || nextTapDue < now) nextTapDue = now
        handler.removeCallbacks(tapTask)
        handler.postDelayed(tapTask, max(0L, nextTapDue - now))
    }

    private fun dispatchNextTap() {
        if (sessionState != "RUNNING" || !tiktokForeground || gestureInFlight) return

        val cps = prefs.getInt("cps", 10).coerceIn(1, 30)
        val interval = timingEngine.intervalForCps(cps)
        val now = SystemClock.uptimeMillis()
        if (nextTapDue == 0L) nextTapDue = now
        if (now < nextTapDue) {
            handler.postDelayed(tapTask, nextTapDue - now)
            return
        }
        nextTapDue += interval
        if (nextTapDue < now) nextTapDue = now + interval

        val density = resources.displayMetrics.density
        val fallbackX = prefs.getInt("marker_x", (150 * density).toInt()) + (26 * density).toInt()
        val fallbackY = prefs.getInt("marker_y", (390 * density).toInt()) + (26 * density).toInt()
        val maxX = (resources.displayMetrics.widthPixels - 1).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - 1).coerceAtLeast(0)
        val x = prefs.getInt("marker_center_x", fallbackX).coerceIn(0, maxX)
        val y = prefs.getInt("marker_center_y", fallbackY).coerceIn(0, maxY)

        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val duration = (interval / 3).coerceIn(8, 22).toLong()
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()

        gestureInFlight = true
        val acceptedByAndroid = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                gestureInFlight = false
                completedCount++
                publishState()
                scheduleNextTap()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                gestureInFlight = false
                cancelledCount++
                publishState()
                scheduleNextTap()
            }
        }, handler)

        if (acceptedByAndroid) {
            sentCount++
            publishState()
        } else {
            gestureInFlight = false
            rejectedCount++
            publishState()
            scheduleNextTap()
        }
    }

    private fun publishState() {
        val visibleState = when {
            sessionState == "RUNNING" && tiktokForeground -> "ACTIVO"
            sessionState == "RUNNING" -> "ESPERANDO TIKTOK"
            sessionState == "PAUSED" -> "PAUSADO"
            else -> "DETENIDO"
        }
        sendBroadcast(
            Intent(ACTION_STATE)
                .setPackage(packageName)
                .putExtra("state", visibleState)
                .putExtra("sent", sentCount)
                .putExtra("completed", completedCount)
                .putExtra("cancelled", cancelledCount)
                .putExtra("rejected", rejectedCount)
                .putExtra("cps", prefs.getInt("cps", 10).coerceIn(1, 30))
        )
    }

    override fun onInterrupt() {
        handler.removeCallbacks(tapTask)
        gestureInFlight = false
        sessionState = "PAUSED"
        prefs.edit().putString("session_state", sessionState).apply()
        publishState()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tapTask)
        gestureInFlight = false
        if (receiverRegistered) {
            try { unregisterReceiver(commandReceiver) } catch (_: Exception) { }
        }
        prefs.edit().putBoolean("accessibility_connected", false).apply()
        super.onDestroy()
    }
}
