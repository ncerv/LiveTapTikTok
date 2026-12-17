package com.ncerv.livetaptiktok

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }
    private lateinit var statusView: TextView
    private lateinit var permissionsView: TextView
    private lateinit var cpsView: TextView
    private lateinit var cpsSeek: SeekBar
    private lateinit var adaptiveSwitch: Switch
    private lateinit var statsView: TextView

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            statusView.text = intent?.getStringExtra("state") ?: "DETENIDO"
            val attempted = intent?.getIntExtra("attempted", 0) ?: 0
            val accepted = intent?.getIntExtra("accepted", 0) ?: 0
            val done = intent?.getIntExtra("completed", 0) ?: 0
            val cancelled = intent?.getIntExtra("cancelled", 0) ?: 0
            val rejected = intent?.getIntExtra("rejected", 0) ?: 0
            val effectiveCps = intent?.getFloatExtra("effective_cps", 0f) ?: 0f
            val averageMs = intent?.getLongExtra("average_gesture_ms", 0L) ?: 0L
            val completionPercent = intent?.getFloatExtra("completion_percent", 0f) ?: 0f
            val activeCps = intent?.getIntExtra("active_cps", currentCps()) ?: currentCps()
            val adaptive = intent?.getBooleanExtra("adaptive_enabled", false) ?: false
            statsView.text = String.format(
                java.util.Locale.US,
                "Intentos: %d · Aceptados: %d\nCompletados: %d · Cancelados: %d · Rechazados: %d\nCPS efectivo (ventana 5 s): %.2f · Activo: %d CPS%s\nFinalización: %.1f%% · Latencia media: %d ms",
                attempted, accepted, done, cancelled, rejected, effectiveCps, activeCps,
                if (adaptive) " (AUTO)" else "", completionPercent, averageMs
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(TapAccessibilityService.ACTION_STATE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
    }

    override fun onStop() {
        try { unregisterReceiver(stateReceiver) } catch (_: Exception) { }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::permissionsView.isInitialized) refreshPermissions()
        if (::cpsSeek.isInitialized) {
            val cps = currentCps()
            cpsSeek.progress = cps - 1
            updateCpsLabel(cps)
        }
        if (::adaptiveSwitch.isInitialized) {
            adaptiveSwitch.isChecked = prefs.getBoolean("adaptive_enabled", false)
        }
        if (::statusView.isInitialized) {
            statusView.text = when (prefs.getString("session_state", "STOPPED")) {
                "RUNNING" -> "ESPERANDO TIKTOK"
                "PAUSED" -> "PAUSADO"
                else -> "DETENIDO"
            }
        }
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF111722.toInt())
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "LiveTap"
            textSize = 32f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Control de toques para minijuegos"
            textSize = 15f
            setTextColor(0xFFABB6C8.toInt())
            setPadding(0, dp(4), 0, dp(18))
        })

        val statusCard = card()
        statusCard.addView(section("Estado de la sesión"))
        statusView = TextView(this).apply {
            text = "DETENIDO"
            textSize = 21f
            setTextColor(0xFFC6B6FF.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(5))
        }
        statusCard.addView(statusView)
        statsView = TextView(this).apply {
            text = "Enviados: 0 · Completados Android: 0 · Cancelados: 0 · Rechazados: 0"
            textSize = 12f
            setTextColor(0xFFABB6C8.toInt())
        }
        statusCard.addView(statsView)
        root.addView(statusCard, cardMargins())

        val speedCard = card()
        speedCard.addView(section("Velocidad de toques"))
        cpsView = TextView(this).apply {
            textSize = 19f
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(4))
        }
        speedCard.addView(cpsView)
        cpsSeek = SeekBar(this).apply {
            max = 29
            progress = currentCps() - 1
            if (Build.VERSION.SDK_INT >= 21) {
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF9A7BFF.toInt())
                thumbTintList = android.content.res.ColorStateList.valueOf(0xFFE1DAFF.toInt())
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val cps = progress + 1
                    updateCpsLabel(cps)
                    if (fromUser) saveCps(cps)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        speedCard.addView(cpsSeek)
        adaptiveSwitch = Switch(this).apply {
            text = "Velocidad adaptativa"
            textSize = 14f
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("adaptive_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("adaptive_enabled", checked).apply()
                sendBroadcast(
                    Intent(TapAccessibilityService.ACTION_CONFIG)
                        .setPackage(packageName)
                        .putExtra("cps", currentCps())
                        .putExtra("adaptive", checked)
                )
            }
        }
        speedCard.addView(adaptiveSwitch, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(4) })
        speedCard.addView(TextView(this).apply {
            text = "Rango manual: 1–30 CPS. En modo adaptativo, el valor elegido es el límite máximo; la aplicación empieza de forma conservadora y ajusta la frecuencia según los callbacks de Android."
            textSize = 12f
            setTextColor(0xFFABB6C8.toInt())
        })
        root.addView(speedCard, cardMargins())

        val actionCard = card()
        actionCard.addView(section("Controles"))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(actionButton("INICIAR", 0xFF7256D9.toInt()) { sendCommand("start") }, weighted())
        row1.addView(actionButton("PAUSAR", 0xFF354052.toInt()) { sendCommand("pause") }, weightedWithGap())
        actionCard.addView(row1)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        row2.addView(actionButton("REANUDAR", 0xFF354052.toInt()) { sendCommand("resume") }, weighted())
        row2.addView(actionButton("DETENER", 0xFF813B4A.toInt()) { sendCommand("stop") }, weightedWithGap())
        actionCard.addView(row2)
        root.addView(actionCard, cardMargins())

        val overlayCard = card()
        overlayCard.addView(section("Panel flotante"))
        overlayCard.addView(TextView(this).apply {
            text = "Muestra controles compactos y un marcador circular arrastrable para elegir el punto de toque."
            textSize = 14f
            setTextColor(0xFFABB6C8.toInt())
            setPadding(0, dp(7), 0, dp(12))
        })
        overlayCard.addView(actionButton("MOSTRAR PANEL FLOTANTE", 0xFF5B55A5.toInt()) { startOverlay() })
        root.addView(overlayCard, cardMargins())

        val permissionsCard = card()
        permissionsCard.addView(section("Permisos necesarios"))
        permissionsView = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFABB6C8.toInt())
            setPadding(0, dp(8), 0, dp(12))
        }
        permissionsCard.addView(permissionsView)
        permissionsCard.addView(actionButton("PERMISO DE VENTANA FLOTANTE", 0xFF354052.toInt()) {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else toast("El permiso ya está activo.")
        })
        permissionsCard.addView(actionButton("CONFIGURAR ACCESIBILIDAD", 0xFF354052.toInt()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
        root.addView(permissionsCard, cardMargins())

        root.addView(TextView(this).apply {
            text = "Los gestos se envían mediante Accesibilidad de Android y se pausan fuera de TikTok. El contador indica gestos completados por Android, no los taps aceptados por el servidor del juego."
            textSize = 12f
            setTextColor(0xFF8792A5.toInt())
            setPadding(dp(2), dp(4), dp(2), 0)
        })
        updateCpsLabel(currentCps())
        refreshPermissions()
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(0xFF202A39.toInt(), dp(18), 0xFF344158.toInt())
    }

    private fun section(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        setTextColor(Color.WHITE)
        setTypeface(null, android.graphics.Typeface.BOLD)
    }

    private fun actionButton(label: String, color: Int, click: () -> Unit) =
        actionButton(label, color, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)), click)

    private fun actionButton(label: String, color: Int, params: LinearLayout.LayoutParams, click: () -> Unit) =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            isClickable = true
            isFocusable = true
            background = rounded(color, dp(12))
            layoutParams = params
            setOnClickListener { click() }
        }

    private fun weighted() = LinearLayout.LayoutParams(0, dp(48), 1f)
    private fun weightedWithGap() = LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(8) }
    private fun cardMargins() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = dp(14)
    }

    private fun refreshPermissions() {
        val overlay = if (Settings.canDrawOverlays(this)) "✓ Ventana flotante activa" else "○ Falta permiso de ventana flotante"
        val accessibility = if (isAccessibilityEnabled()) "✓ Accesibilidad activa" else "○ Falta activar LiveTap en Accesibilidad"
        permissionsView.text = "$overlay\n$accessibility"
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, TapAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun currentCps() = prefs.getInt("cps", 10).coerceIn(1, 30)

    private fun updateCpsLabel(cps: Int) {
        val adaptive = prefs.getBoolean("adaptive_enabled", false)
        cpsView.text = if (adaptive) {
            "$cps CPS máx. · modo adaptativo"
        } else {
            "$cps CPS  ·  intervalo teórico " + (1000 / cps) + " ms"
        }
    }

    private fun saveCps(cps: Int) {
        prefs.edit().putInt("cps", cps).apply()
        sendBroadcast(
            Intent(TapAccessibilityService.ACTION_CONFIG)
                .setPackage(packageName)
                .putExtra("cps", cps)
                .putExtra("adaptive", prefs.getBoolean("adaptive_enabled", false))
        )
    }

    private fun sendCommand(command: String) {
        if (command == "start" || command == "resume") {
            if (!isAccessibilityEnabled()) {
                toast("Activa primero LiveTap en los ajustes de Accesibilidad.")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                return
            }
            if (!Settings.canDrawOverlays(this)) {
                toast("Activa primero el permiso de ventana flotante.")
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return
            }
            startOverlay()
        }
        sendBroadcast(Intent(TapAccessibilityService.ACTION_CONTROL).setPackage(packageName).putExtra("command", command))
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Primero concede el permiso de ventana flotante.")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        try {
            val overlayIntent = Intent(this, TapOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(overlayIntent) else startService(overlayIntent)
            toast("Panel flotante iniciado.")
        } catch (error: Exception) {
            toast("No se pudo abrir el panel: " + error.javaClass.simpleName)
        }
    }

    private fun rounded(fill: Int, radius: Int, stroke: Int = fill) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), stroke)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
