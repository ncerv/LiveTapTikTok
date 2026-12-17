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
        private const val FOREGROUND_REFRESH_DELAY_MS = 120L
        private const val FOREGROUND_RETRY_MS = 500L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private val timingEngine = RustTimingEngine()

    private var sessionState = "STOPPED"
    private var accessibilityReady = false
    private var tiktokForeground = false
    private var gestureInFlight = false
    private var nextTapDue = 0L

    // Android dispatch metrics only; these are not TikTok like confirmations.
    private val performanceMetrics = GesturePerformanceMetrics()
    private var adaptiveEnabled = false
    private var adaptiveController: AdaptiveRateController? = null
    private var receiverRegistered = false

    private val tapTask = Runnable { dispatchNextTap() }
    private val foregroundRefreshTask = Runnable { refreshForegroundState() }
    private val foregroundRetryTask = Runnable {
        if (sessionState == "RUNNING" && accessibilityReady && !tiktokForeground) {
            // refreshForegroundState() schedules exactly one next retry if still waiting.
            refreshForegroundState()
        }
    }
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
                    val edit = prefs.edit().putInt("cps", cps)
                    if (intent.hasExtra("adaptive")) {
                        adaptiveEnabled = intent.getBooleanExtra("adaptive", false)
                        edit.putBoolean("adaptive_enabled", adaptiveEnabled)
                    }
                    edit.apply()

                    if (adaptiveEnabled) {
                        if (adaptiveController == null && sessionState == "RUNNING") {
                            initializeAdaptiveController()
                        } else {
                            adaptiveController?.setCeiling(cps)
                        }
                    } else {
                        adaptiveController = null
                    }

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
        adaptiveEnabled = prefs.getBoolean("adaptive_enabled", false)
        performanceMetrics.reset(SystemClock.uptimeMillis())
        adaptiveController = null
        if (sessionState == "RUNNING") {
            // Allow the overlay to refresh its touch-through state before dispatch resumes.
            nextTapDue = SystemClock.uptimeMillis() + 120L
            if (adaptiveEnabled) initializeAdaptiveController()
        }
        publishState()
        requestForegroundRefresh(0L)
        if (sessionState == "RUNNING") {
            scheduleForegroundRetry()
            handler.removeCallbacks(statsRefreshTask)
            handler.postDelayed(statsRefreshTask, 1_000L)
        }
    }

    private fun handleCommand(command: String) {
        when (command) {
            "start" -> {
                if (sessionState == "STOPPED") {
                    resetCounters()
                    if (adaptiveEnabled) initializeAdaptiveController()
                }
                sessionState = "RUNNING"
                // Keep the existing short overlay hand-off delay.
                nextTapDue = SystemClock.uptimeMillis() + 120L
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                requestForegroundRefresh(0L)
                scheduleForegroundRetry()
                handler.removeCallbacks(statsRefreshTask)
                handler.postDelayed(statsRefreshTask, 1_000L)
            }
            "pause" -> {
                sessionState = "PAUSED"
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(foregroundRetryTask)
                handler.removeCallbacks(foregroundRefreshTask)
                handler.removeCallbacks(statsRefreshTask)
                nextTapDue = 0L
            }
            "resume" -> {
                sessionState = "RUNNING"
                if (adaptiveEnabled && adaptiveController == null) initializeAdaptiveController()
                prefs.edit().putString("session_state", sessionState).apply()
                nextTapDue = SystemClock.uptimeMillis()
                handler.removeCallbacks(tapTask)
                requestForegroundRefresh(0L)
                scheduleForegroundRetry()
                handler.removeCallbacks(statsRefreshTask)
                handler.postDelayed(statsRefreshTask, 1_000L)
            }
            "stop" -> {
                sessionState = "STOPPED"
                adaptiveController = null
                prefs.edit().putString("session_state", sessionState).apply()
                handler.removeCallbacks(tapTask)
                handler.removeCallbacks(foregroundRetryTask)
                handler.removeCallbacks(foregroundRefreshTask)
                handler.removeCallbacks(statsRefreshTask)
                nextTapDue = 0L
            }
            "refresh" -> requestForegroundRefresh(0L)
        }
        publishState()
    }

    private fun resetCounters() {
        performanceMetrics.reset(SystemClock.uptimeMillis())
        adaptiveController = null
    }

    private fun initializeAdaptiveController() {
        val now = SystemClock.uptimeMillis()
        val ceiling = prefs.getInt("cps", 10).coerceIn(1, 30)
        val initial = minOf(5, ceiling)
        adaptiveController = AdaptiveRateController(
            initialCps = initial,
            ceilingCps = ceiling,
            startedAtMs = now,
            baseline = performanceMetrics.snapshot(now)
        )
    }

    private fun activeCps(): Int {
        val manualCeiling = prefs.getInt("cps", 10).coerceIn(1, 30)
        return if (adaptiveEnabled) {
            adaptiveController?.currentCps ?: minOf(5, manualCeiling)
        } else {
            manualCeiling
        }
    }

    private fun evaluateAdaptiveRate() {
        if (!adaptiveEnabled || sessionState != "RUNNING" || !tiktokForeground) return
        val now = SystemClock.uptimeMillis()
        val controller = adaptiveController ?: return
        val before = controller.currentCps
        val after = controller.evaluate(now, performanceMetrics.snapshot(now))
        if (after != before) {
            nextTapDue = now
            handler.removeCallbacks(tapTask)
            if (!gestureInFlight && tiktokForeground && accessibilityReady) {
                scheduleNextTap()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val eventPackage = event.packageName?.toString()
                // State-change events reliably identify an app switch. Ignore our own
                // package here because non-focusable overlay windows can generate noise;
                // the active-root query below resolves which app actually owns the window.
                if (!eventPackage.isNullOrBlank() && eventPackage != packageName) {
                    applyForegroundState(TikTokPackageMatcher.isTikTok(eventPackage))
                }
                requestForegroundRefresh(FOREGROUND_REFRESH_DELAY_MS)
            }

            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // These events may omit packageName or refer to a child/overlay window.
                // Coalesce them and inspect only the active root's package name.
                requestForegroundRefresh(FOREGROUND_REFRESH_DELAY_MS)
            }
        }
    }

    private fun requestForegroundRefresh(delayMs: Long) {
        if (!accessibilityReady) return
        handler.removeCallbacks(foregroundRefreshTask)
        handler.postDelayed(foregroundRefreshTask, delayMs.coerceAtLeast(0L))
    }

    private fun scheduleForegroundRetry() {
        if (sessionState != "RUNNING" || !accessibilityReady || tiktokForeground) return
        handler.removeCallbacks(foregroundRetryTask)
        handler.postDelayed(foregroundRetryTask, FOREGROUND_RETRY_MS)
    }

    /**
     * Read only the package name of Android's active accessibility root.
     * No view text, hierarchy, or TikTok content is inspected.
     */
    private fun readActiveWindowPackage(): String? {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            root.packageName?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun refreshForegroundState() {
        if (!accessibilityReady) return

        val activePackage = readActiveWindowPackage()
        if (activePackage != null) {
            applyForegroundState(TikTokPackageMatcher.isTikTok(activePackage))
        }

        if (sessionState == "RUNNING" && !tiktokForeground) {
            scheduleForegroundRetry()
        }
    }

    private fun applyForegroundState(isTikTok: Boolean) {
        val changed = tiktokForeground != isTikTok
        tiktokForeground = isTikTok

        if (isTikTok) {
            handler.removeCallbacks(foregroundRetryTask)
            if (sessionState == "RUNNING" && accessibilityReady) {
                if (nextTapDue == 0L) nextTapDue = SystemClock.uptimeMillis()
                scheduleNextTap()
            }
        } else {
            handler.removeCallbacks(tapTask)
            nextTapDue = 0L
        }

        if (changed) publishState()
    }

    private fun scheduleNextTap() {
        if (sessionState != "RUNNING" || !accessibilityReady || !tiktokForeground || gestureInFlight) return
        val interval = timingEngine.intervalForCps(activeCps())
        val now = SystemClock.uptimeMillis()
        if (nextTapDue == 0L || nextTapDue < now) nextTapDue = now
        handler.removeCallbacks(tapTask)
        handler.postDelayed(tapTask, max(0L, nextTapDue - now))
    }

    private fun dispatchNextTap() {
        if (sessionState != "RUNNING" || !accessibilityReady || !tiktokForeground || gestureInFlight) return

        val cps = activeCps()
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
        val dispatchStartedAt = SystemClock.uptimeMillis()
        performanceMetrics.recordAttempt()
        val acceptedByAndroid = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                val completedAt = SystemClock.uptimeMillis()
                gestureInFlight = false
                performanceMetrics.recordCompleted(completedAt - dispatchStartedAt, completedAt)
                evaluateAdaptiveRate()
                publishState()
                scheduleNextTap()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                gestureInFlight = false
                performanceMetrics.recordCancelled()
                evaluateAdaptiveRate()
                publishState()
                scheduleNextTap()
            }
        }, handler)

        if (acceptedByAndroid) {
            performanceMetrics.recordAccepted()
            publishState()
        } else {
            gestureInFlight = false
            performanceMetrics.recordRejected()
            evaluateAdaptiveRate()
            publishState()
            scheduleNextTap()
        }
    }

    private fun publishState() {
        val visibleState = when {
            !accessibilityReady -> "ACCESIBILIDAD OFF"
            sessionState == "RUNNING" && tiktokForeground -> "ACTIVO"
            sessionState == "RUNNING" -> "ESPERANDO TIKTOK"
            sessionState == "PAUSED" -> "PAUSADO"
            else -> "DETENIDO"
        }
        val snapshot = performanceMetrics.snapshot(SystemClock.uptimeMillis())
        sendBroadcast(
            Intent(ACTION_STATE)
                .setPackage(packageName)
                .putExtra("state", visibleState)
                .putExtra("attempted", snapshot.attempts)
                .putExtra("accepted", snapshot.accepted)
                .putExtra("sent", snapshot.accepted) // Backward-compatible field for older panels.
                .putExtra("completed", snapshot.completed)
                .putExtra("cancelled", snapshot.cancelled)
                .putExtra("rejected", snapshot.rejected)
                .putExtra("completion_percent", snapshot.completionPercent)
                .putExtra("effective_cps", snapshot.effectiveCps)
                .putExtra("average_gesture_ms", snapshot.averageGestureMs)
                .putExtra("total_gesture_ms", snapshot.totalGestureMs)
                .putExtra("cps", prefs.getInt("cps", 10).coerceIn(1, 30))
                .putExtra("active_cps", activeCps())
                .putExtra("adaptive_enabled", adaptiveEnabled)
                .putExtra("accessibility_connected", accessibilityReady)
        )
    }

    private fun markAccessibilityUnavailable() {
        if (!accessibilityReady && !prefs.getBoolean("accessibility_connected", false)) return
        accessibilityReady = false
        tiktokForeground = false
        gestureInFlight = false
        nextTapDue = 0L
        handler.removeCallbacks(tapTask)
        handler.removeCallbacks(foregroundRefreshTask)
        handler.removeCallbacks(foregroundRetryTask)
        handler.removeCallbacks(statsRefreshTask)
        prefs.edit().putBoolean("accessibility_connected", false).apply()
        publishState()
    }

    override fun onInterrupt() {
        // An interruption is not a user-requested pause. Keep RUNNING intent and
        // re-check the foreground app; when the service is usable again it can resume.
        handler.removeCallbacks(tapTask)
        gestureInFlight = false
        tiktokForeground = false
        nextTapDue = 0L
        publishState()
        if (sessionState == "RUNNING" && accessibilityReady) {
            requestForegroundRefresh(FOREGROUND_RETRY_MS)
            scheduleForegroundRetry()
        }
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
        handler.removeCallbacks(foregroundRefreshTask)
        handler.removeCallbacks(foregroundRetryTask)
        handler.removeCallbacks(statsRefreshTask)
        if (receiverRegistered) {
            try { unregisterReceiver(commandReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        super.onDestroy()
    }
}
