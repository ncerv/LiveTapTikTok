package com.ncerv.livetaptiktok

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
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
    private lateinit var adaptiveHint: TextView
    private lateinit var statsView: TextView
    private var updatingAdaptiveSwitch = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra("state") ?: "DETENIDO"
            statusView.text = state
            statusView.setTextColor(when (state) {
                "ACTIVO" -> GREEN
                "PAUSADO" -> AMBER
                "ESPERANDO TIKTOK" -> CYAN
                else -> PURPLE_LIGHT
            })

            val attempted = intent?.getIntExtra("attempted", 0) ?: 0
            val accepted = intent?.getIntExtra("accepted", 0) ?: 0
            val completed = intent?.getIntExtra("completed", 0) ?: 0
            val cancelled = intent?.getIntExtra("cancelled", 0) ?: 0
            val rejected = intent?.getIntExtra("rejected", 0) ?: 0
            val effectiveCps = intent?.getFloatExtra("effective_cps", 0f) ?: 0f
            val averageMs = intent?.getLongExtra("average_gesture_ms", 0L) ?: 0L
            val completionPercent = intent?.getFloatExtra("completion_percent", 0f) ?: 0f
            val activeCps = intent?.getIntExtra("active_cps", currentCps()) ?: currentCps()
            val adaptive = intent?.getBooleanExtra("adaptive_enabled", false) ?: false
            statsView.text = String.format(
                java.util.Locale.US,
                "GESTOS ANDROID\nIntentos       %d       Aceptados       %d\nCompletados  %d       Cancelados    %d\nRechazados   %d       Finalización  %.1f%%\n\nVELOCIDAD MEDIDA\n%.2f CPS efectivos     ·     %d ms de callback\nActivo: %d CPS%s",
                attempted, accepted, completed, cancelled, rejected, completionPercent,
                effectiveCps, averageMs, activeCps, if (adaptive) " · AUTO" else ""
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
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
            updatingAdaptiveSwitch = true
            adaptiveSwitch.isChecked = prefs.getBoolean("adaptive_enabled", false)
            updatingAdaptiveSwitch = false
            updateAdaptiveHint()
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
            setBackgroundColor(BG)
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = TextView(this).apply {
            text = "LT"
            gravity = Gravity.CENTER
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = gradient(0xFF8872FF.toInt(), 0xFF4E3AB8.toInt(), dp(14))
            elevation = dp(5).toFloat()
        }
        brandRow.addView(logo, LinearLayout.LayoutParams(dp(48), dp(48)))
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brandText.addView(text("LIVETAP", 15f, WHITE, true))
        brandText.addView(text("TIKTOK LIVE TOOLS", 9f, MUTED, true).apply { letterSpacing = 0.13f })
        brandRow.addView(brandText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        brandRow.addView(pill("v1.4.0", 0xFF282542.toInt(), PURPLE_LIGHT))
        root.addView(brandRow)

        root.addView(text("Controla el ritmo.", 29f, WHITE, true).apply {
            setPadding(0, dp(24), 0, dp(3))
        })
        root.addView(text("Ajusta la velocidad y el punto de toque con precisión.", 13f, MUTED).apply {
            setPadding(0, 0, 0, dp(20))
        })

        val statusCard = card()
        val statusHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusHeader.addView(text("ESTADO DE SESIÓN", 10f, MUTED, true).apply {
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusHeader.addView(pill("EN TIEMPO REAL", 0xFF18312F.toInt(), GREEN))
        statusCard.addView(statusHeader)
        statusView = text("DETENIDO", 24f, PURPLE_LIGHT, true).apply {
            setPadding(0, dp(12), 0, dp(5))
        }
        statusCard.addView(statusView)
        statusCard.addView(text("Las estadísticas reflejan gestos procesados por Android.", 11f, MUTED))
        statsView = text(
            "GESTOS ANDROID\nIntentos 0 · Aceptados 0 · Completados 0\nCancelados 0 · Rechazados 0",
            11f, 0xFFC5CEE0.toInt()
        ).apply {
            setPadding(0, dp(16), 0, 0)
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        statusCard.addView(statsView)
        root.addView(statusCard, cardMargins())

        val speedCard = card()
        speedCard.addView(section("Velocidad de toques", "Selecciona tu límite de CPS"))
        cpsView = text("", 21f, WHITE, true).apply { setPadding(0, dp(15), 0, dp(2)) }
        speedCard.addView(cpsView)
        cpsSeek = SeekBar(this).apply {
            max = 29
            progress = currentCps() - 1
            if (Build.VERSION.SDK_INT >= 21) {
                progressTintList = ColorStateList.valueOf(PURPLE)
                thumbTintList = ColorStateList.valueOf(WHITE)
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
        speedCard.addView(cpsSeek, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { topMargin = dp(5) })

        val range = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        range.addView(text("1 CPS", 10f, MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        range.addView(text("30 CPS", 10f, MUTED))
        speedCard.addView(range)

        adaptiveSwitch = Switch(this).apply {
            text = "Velocidad adaptativa"
            textSize = 14f
            setTextColor(WHITE)
            thumbTintList = ColorStateList.valueOf(WHITE)
            trackTintList = ColorStateList.valueOf(PURPLE_LIGHT)
            isChecked = prefs.getBoolean("adaptive_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                if (updatingAdaptiveSwitch) return@setOnCheckedChangeListener
                prefs.edit().putBoolean("adaptive_enabled", checked).apply()
                sendBroadcast(
                    Intent(TapAccessibilityService.ACTION_CONFIG)
                        .setPackage(packageName)
                        .putExtra("cps", currentCps())
                        .putExtra("adaptive", checked)
                )
                updateCpsLabel(currentCps())
                updateAdaptiveHint()
            }
        }
        speedCard.addView(adaptiveSwitch, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(10) })
        adaptiveHint = text("", 11f, MUTED).apply {
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        speedCard.addView(adaptiveHint)
        root.addView(speedCard, cardMargins())
        updateCpsLabel(currentCps())
        updateAdaptiveHint()

        val controlsCard = card()
        controlsCard.addView(section("Controles", "Gestiona la sesión"))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(actionButton("INICIAR", PURPLE, 0xFF5640C1.toInt()) {
            sendCommand("start")
        }, weighted())
        row1.addView(actionButton("PAUSAR", 0xFF34415A.toInt(), 0xFF263247.toInt()) {
            sendCommand("pause")
        }, weightedWithGap())
        controlsCard.addView(row1)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(9), 0, 0)
        }
        row2.addView(actionButton("REANUDAR", 0xFF34415A.toInt(), 0xFF263247.toInt()) {
            sendCommand("resume")
        }, weighted())
        row2.addView(actionButton("DETENER", 0xFF984C60.toInt(), 0xFF71384A.toInt()) {
            sendCommand("stop")
        }, weightedWithGap())
        controlsCard.addView(row2)
        root.addView(controlsCard, cardMargins())

        val overlayCard = card()
        overlayCard.addView(section("Panel flotante", "Controles siempre visibles sobre TikTok"))
        overlayCard.addView(text(
            "Mueve el panel y coloca el marcador TAP sobre el punto donde quieras enviar los gestos.",
            12f, MUTED
        ).apply { setPadding(0, dp(10), 0, dp(14)) })
        overlayCard.addView(actionButton("MOSTRAR PANEL FLOTANTE", 0xFF287E8B.toInt(), 0xFF205B78.toInt()) {
            startOverlay()
        })
        root.addView(overlayCard, cardMargins())

        val permissionsCard = card()
        permissionsCard.addView(section("Permisos", "Necesarios para ejecutar los gestos"))
        permissionsView = text("", 12f, 0xFFC5CEE0.toInt()).apply {
            setPadding(0, dp(12), 0, dp(14))
            setLineSpacing(dp(5).toFloat(), 1f)
        }
        permissionsCard.addView(permissionsView)
        permissionsCard.addView(actionButton("PERMISO DE VENTANA FLOTANTE", 0xFF34415A.toInt(), 0xFF263247.toInt()) {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else toast("El permiso ya está activo.")
        })
        permissionsCard.addView(actionButton("CONFIGURAR ACCESIBILIDAD", 0xFF34415A.toInt(), 0xFF263247.toInt()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(9) })
        root.addView(permissionsCard, cardMargins())

        root.addView(text(
            "Nota: Android informa si completa el gesto. LiveTap no puede verificar si TikTok lo contabilizó como like o punto del minijuego.",
            10f, 0xFF77839A.toInt()
        ).apply { setPadding(dp(3), dp(5), dp(3), 0) })
        refreshPermissions()
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(17), dp(17), dp(17))
        background = gradient(0xFF202B40.toInt(), 0xFF182234.toInt(), dp(20), 0xFF34445F.toInt())
        elevation = dp(2).toFloat()
    }

    private fun section(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 16f, WHITE, true))
        addView(text(subtitle, 11f, MUTED).apply { setPadding(0, dp(4), 0, 0) })
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun pill(value: String, fill: Int, foreground: Int) = TextView(this).apply {
        text = value
        textSize = 9f
        letterSpacing = 0.08f
        gravity = Gravity.CENTER
        setTextColor(foreground)
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = rounded(fill, dp(20))
    }

    private fun actionButton(label: String, start: Int, end: Int, click: () -> Unit) =
        actionButton(label, start, end, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(49)), click)

    private fun actionButton(
        label: String,
        start: Int,
        end: Int,
        params: LinearLayout.LayoutParams,
        click: () -> Unit
    ) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 11f
        letterSpacing = 0.04f
        setTextColor(WHITE)
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        isClickable = true
        isFocusable = true
        background = gradient(start, end, dp(13))
        elevation = dp(2).toFloat()
        layoutParams = params
        setOnClickListener { click() }
    }

    private fun weighted() = LinearLayout.LayoutParams(0, dp(49), 1f)
    private fun weightedWithGap() = LinearLayout.LayoutParams(0, dp(49), 1f).apply { leftMargin = dp(9) }
    private fun cardMargins() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(14) }

    private fun refreshPermissions() {
        val overlay = if (Settings.canDrawOverlays(this)) "● Ventana flotante activa" else "○ Falta permiso de ventana flotante"
        val accessibility = if (isAccessibilityEnabled()) "● Accesibilidad activa" else "○ Falta activar LiveTap en Accesibilidad"
        permissionsView.text = "$overlay\n$accessibility"
        permissionsView.setTextColor(if (Settings.canDrawOverlays(this) && isAccessibilityEnabled()) GREEN else AMBER)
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
            "AUTO  ·  tope ${minOf(cps, AdaptiveRateController.MAX_ADAPTIVE_CPS)} CPS"
        } else {
            "$cps CPS  ·  intervalo teórico ${1000 / cps} ms"
        }
    }

    private fun updateAdaptiveHint() {
        val adaptive = prefs.getBoolean("adaptive_enabled", false)
        adaptiveHint.text = when {
            adaptive -> "Inicia en hasta 8 CPS y sube 1 CPS cada 5 segundos si Android reporta callbacks saludables. Límite automático: 20 CPS."
            currentCps() > 20 -> "En tus pruebas, por encima de 20 CPS los toques dejan de reflejarse de forma continua. El modo manual conserva el valor elegido."
            else -> "El modo automático ajusta la frecuencia según los tiempos de respuesta de Android; no puede comprobar los likes registrados por TikTok."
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
        updateAdaptiveHint()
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

    private fun gradient(start: Int, end: Int, radius: Int, stroke: Int? = null) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)
    ).apply {
        cornerRadius = radius.toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun rounded(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private val BG = 0xFF0D1320.toInt()
        private val WHITE = Color.WHITE
        private val MUTED = 0xFFA2AEC2.toInt()
        private val PURPLE = 0xFF7660E8.toInt()
        private val PURPLE_LIGHT = 0xFFCCBEFF.toInt()
        private val CYAN = 0xFF76DCE5.toInt()
        private val GREEN = 0xFF75D6B3.toInt()
        private val AMBER = 0xFFFFC66E.toInt()
    }
}
