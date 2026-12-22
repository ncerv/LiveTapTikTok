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

/**
 * Android adapter only: permission lifecycle and dispatchGesture().
 * Rate control, scheduling deadlines, adaptive behavior and statistics live in Rust.
 *
 * GLOBAL mode is intentional: a running session sends gestures at the saved marker
 * position in whichever app is currently underneath it. Keep the visible panel nearby
 * so the user can pause or stop before interacting with another app.
 */
class TapAccessibilityService : AccessibilityService() {
    companion object {
        const val ACTION_CONTROL = "com.ncerv.livetaptiktok.CONTROL"
        const val ACTION_CONFIG = "com.ncerv.livetaptiktok.CONFIG"
        const val ACTION_STATE = "com.ncerv.livetaptiktok.STATE"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private val engine by lazy { RustTapEngine() }

    private var sessionState = "STOPPED"
    private var accessibilityReady = false
    private var gestureInFlight = false
    private var receiverRegistered = false

    private val tapTask = Runnable { dispatchNextTap() }
    private val statsRefreshTask = object : Runnable {
        override fun run() {
            if (sessionState == "RUNNING" && accessibilityReady) {
                evaluateAdaptiveRate()
                publishState()
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_CONTROL -> handleCommand(intent.getStringExtra("command") ?: return)
                ACTION_CONFIG -> {
                    val cps = intent.getIntExtra("cps", prefs.getInt("cps", 10)).coerceIn(1, 30)
                    val adaptive = intent.getBooleanExtra(
                        "adaptive", prefs.getBoolean("adaptive_enabled", false)
                    )
                    prefs.edit()
                        .putInt("cps", cps)
                        .putBoolean("adaptive_enabled", adaptive)
                        .apply()

                    engine.configure(cps, adaptive, SystemClock.uptimeMillis())
                    handler.removeCallbacks(tapTask)
                    if (sessionState == "RUNNING") scheduleNextTap()
                    publishState()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()

        if (!receiverRegistered) {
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
        }

        accessibilityReady = true
        prefs.edit().putBoolean("accessibility_connected", true).apply()
        sessionState = prefs.getString("session_state", "STOPPED") ?: "STOPPED"

        val now = SystemClock.uptimeMillis()
        engine.configure(
            prefs.getInt("cps", 10).coerceIn(1, 30),
            prefs.getBoolean("adaptive_enabled", false),
            now
        )
        if (sessionState == "RUNNING") {
            engine.start(now, true)
            handler.removeCallbacks(statsRefreshTask)
            handler.postDelayed(statsRefreshTask, 1_000L)
            scheduleNextTap()
        } else {
            engine.stop()
        }
        publishState()
    }

    private fun handleCommand(command: String) {
        val now = SystemClock.uptimeMillis()
        when (command) {
            "start" -> {
                val reset = sessionState == "STOPPED"
                sessionState = "RUNNING"
                prefs.edit().putString("session_state", sessionState).apply()
                engine.start(now, reset)
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(statsRefreshTask)
                handler.postDelayed(statsRefreshTask, 1_000L)
                scheduleNextTap()
            }
            "pause" -> {
                sessionState = "PAUSED"
                prefs.edit().putString("session_state", sessionState).apply()
                engine.pause()
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(statsRefreshTask)
            }
            "resume" -> {
                sessionState = "RUNNING"
                prefs.edit().putString("session_state", sessionState).apply()
                engine.start(now, false)
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(statsRefreshTask)
                handler.postDelayed(statsRefreshTask, 1_000L)
                scheduleNextTap()
            }
            "stop" -> {
                sessionState = "STOPPED"
                prefs.edit().putString("session_state", sessionState).apply()
                engine.stop()
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(statsRefreshTask)
            }
        }
        publishState()
    }

    private fun evaluateAdaptiveRate() {
        if (!prefs.getBoolean("adaptive_enabled", false) || sessionState != "RUNNING") return
        val now = SystemClock.uptimeMillis()
        val before = engine.activeCps()
        val after = engine.evaluateAdaptiveRate(now)
        if (after != before) {
            handler.removeCallbacks(tapTask)
            if (!gestureInFlight && accessibilityReady) scheduleNextTap()
        }
    }

    private fun scheduleNextTap() {
        if (sessionState != "RUNNING" || !accessibilityReady || gestureInFlight) return
        val delay = engine.delayUntilDue(SystemClock.uptimeMillis())
        if (delay < 0L) return
        handler.removeCallbacks(tapTask)
        handler.postDelayed(tapTask, delay)
    }

    private fun dispatchNextTap() {
        if (sessionState != "RUNNING" || !accessibilityReady || gestureInFlight) return

        val now = SystemClock.uptimeMillis()
        val delay = engine.delayUntilDue(now)
        if (delay < 0L) return
        if (delay > 0L) {
            handler.postDelayed(tapTask, delay)
            return
        }

        val cps = engine.activeCps()
        val interval = engine.intervalMs(cps)
        engine.recordAttempt(now)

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
        val dispatchStartedAt = SystemClock.uptimeMillis()
        val acceptedByAndroid = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                val completedAt = SystemClock.uptimeMillis()
                gestureInFlight = false
                engine.recordCompleted(completedAt - dispatchStartedAt, completedAt)
                evaluateAdaptiveRate()
                publishState()
                scheduleNextTap()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                gestureInFlight = false
                engine.recordCancelled()
                evaluateAdaptiveRate()
                publishState()
                scheduleNextTap()
            }
        }, handler)

        if (acceptedByAndroid) {
            engine.recordAccepted()
        } else {
            gestureInFlight = false
            engine.recordRejected()
            evaluateAdaptiveRate()
            publishState()
            scheduleNextTap()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused. The tap engine does not inspect the foreground app,
        // window package names or content-change events.
    }

    private fun publishState() {
        val visibleState = when {
            !accessibilityReady -> "ACCESIBILIDAD OFF"
            sessionState == "RUNNING" -> "ACTIVO GLOBAL"
            sessionState == "PAUSED" -> "PAUSADO"
            else -> "DETENIDO"
        }
        val now = SystemClock.uptimeMillis()
        val snapshot = engine.snapshot(now)
        sendBroadcast(
            Intent(ACTION_STATE)
                .setPackage(packageName)
                .putExtra("state", visibleState)
                .putExtra("mode", "GLOBAL")
                .putExtra("attempted", snapshot.attempts)
                .putExtra("accepted", snapshot.accepted)
                .putExtra("sent", snapshot.accepted)
                .putExtra("completed", snapshot.completed)
                .putExtra("cancelled", snapshot.cancelled)
                .putExtra("rejected", snapshot.rejected)
                .putExtra("completion_percent", snapshot.completionPercent)
                .putExtra("effective_cps", snapshot.effectiveCps)
                .putExtra("average_gesture_ms", snapshot.averageGestureMs)
                .putExtra("average_completion_gap_ms", snapshot.averageCompletionGapMs)
                .putExtra("max_completion_gap_ms", snapshot.maxCompletionGapMs)
                .putExtra("total_gesture_ms", snapshot.totalGestureMs)
                .putExtra("cps", prefs.getInt("cps", 10).coerceIn(1, 30))
                .putExtra("active_cps", engine.activeCps())
                .putExtra("adaptive_enabled", prefs.getBoolean("adaptive_enabled", false))
                .putExtra("accessibility_connected", accessibilityReady)
        )
    }

    private fun markAccessibilityUnavailable() {
        if (!accessibilityReady && !prefs.getBoolean("accessibility_connected", false)) return
        accessibilityReady = false
        gestureInFlight = false
        engine.pause()
        handler.removeCallbacks(tapTask)
        handler.removeCallbacks(statsRefreshTask)
        prefs.edit().putBoolean("accessibility_connected", false).apply()
        publishState()
    }

    override fun onInterrupt() {
        handler.removeCallbacks(tapTask)
        gestureInFlight = false
        if (sessionState == "RUNNING" && accessibilityReady) {
            engine.start(SystemClock.uptimeMillis(), false)
            handler.postDelayed({
                if (sessionState == "RUNNING" && accessibilityReady) scheduleNextTap()
            }, 250L)
        }
        publishState()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        markAccessibilityUnavailable()
        if (receiverRegistered) {
            try { unregisterReceiver(commandReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        markAccessibilityUnavailable()
        handler.removeCallbacks(tapTask)
        handler.removeCallbacks(statsRefreshTask)
        if (receiverRegistered) {
            try { unregisterReceiver(commandReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        engine.close()
        super.onDestroy()
    }
}
