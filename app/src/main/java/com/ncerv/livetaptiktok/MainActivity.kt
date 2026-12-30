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
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * LiveTap — precision control surface.
 * Flat graphite palette, restrained acid-green accent, compact information hierarchy.
 */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("livetap", MODE_PRIVATE) }

    private lateinit var statusView: TextView
    private lateinit var statusDot: View
    private lateinit var permissionsView: TextView
    private lateinit var cpsView: TextView
    private lateinit var cpsDetailView: TextView
    private lateinit var cpsSeek: SeekBar
    private lateinit var adaptiveSwitch: Switch
    private lateinit var adaptiveHint: TextView
    private lateinit var completedMetric: TextView
    private lateinit var rateMetric: TextView
    private lateinit var callbackMetric: TextView
    private lateinit var gapMetric: TextView
    private var updatingAdaptiveSwitch = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra("state") ?: "DETENIDO"
            renderStatus(state)

            completedMetric.text = (intent?.getIntExtra("completed", 0) ?: 0).toString()
            rateMetric.text = String.format(
                java.util.Locale.US,
                "%.1f",
                intent?.getFloatExtra("effective_cps", 0f) ?: 0f
            )
            callbackMetric.text = (intent?.getLongExtra("average_gesture_ms", 0L) ?: 0L).toString() + " ms"
            gapMetric.text = (intent?.getLongExtra("max_completion_gap_ms", 0L) ?: 0L).toString() + " ms"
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
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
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
            val state = when (prefs.getString("session_state", "STOPPED")) {
                "RUNNING" -> "ACTIVO GLOBAL"
                "PAUSED" -> "PAUSADO"
                else -> "DETENIDO"
            }
            renderStatus(state)
        }
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            background = GlassBackdropDrawable(dp(34))
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(30))
        }
        scroll.addView(root)
        setContentView(scroll)

        // Minimal wordmark and edition line.
        val masthead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val monogram = TextView(this).apply {
            text = "LT"
            gravity = Gravity.CENTER
            textSize = 13f
            letterSpacing = 0.02f
            setTextColor(INK)
            typeface = Typeface.create("monospace", Typeface.BOLD)
            background = pixel(ACID, YELLOW, ORANGE)
        }
        masthead.addView(monogram, LinearLayout.LayoutParams(dp(38), dp(34)))

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
        }
        brand.addView(text("PIXEL / GLASS", 13f, PAPER, true).apply { letterSpacing = 0.08f })
        brand.addView(text("LIQUID GLASS CONTROL", 8f, MUTED, true).apply {
            letterSpacing = 0.12f
            setPadding(0, dp(2), 0, 0)
        })
        masthead.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        masthead.addView(text("BUILD 1.8.0", 9f, MUTED, true).apply {
            typeface = Typeface.MONOSPACE
        })
        root.addView(masthead)

        root.addView(divider(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(17); bottomMargin = dp(22) })

        root.addView(text("PIXEL 01  /  GLOBAL CONTROL", 9f, GlassPalette.MUTED, true).apply { letterSpacing = 0.10f })
        root.addView(text("Toca.\nPausa.\nControla.", 30f, PAPER, true).apply {
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setLineSpacing(dp(-2).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(15))
        })

        // Status strip — no glow or animated badge.
        val statusStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = pixel(SURFACE, GlassPalette.EDGE, GlassPalette.SHADOW)
        }
        statusDot = View(this).apply { background = pixel(MUTED, MUTED, PURPLE) }
        statusStrip.addView(statusDot, LinearLayout.LayoutParams(dp(7), dp(7)))
        statusView = text("DETENIDO", 11f, PAPER, true).apply {
            letterSpacing = 0.09f
            setPadding(dp(9), 0, 0, 0)
        }
        statusStrip.addView(statusView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusStrip.addView(text("TOUCH ANYWHERE", 8f, MUTED, true).apply {
            letterSpacing = 0.05f
        })
        root.addView(statusStrip)

        // Speed control: a single panel, typography does the work.
        val speedPanel = panel()
        speedPanel.addView(sectionLabel("01", "VELOCIDAD"))
        val numberRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, dp(15), 0, dp(1))
        }
        cpsView = text("", 42f, PAPER, false).apply {
            typeface = Typeface.create("monospace", Typeface.BOLD)
            includeFontPadding = false
        }
        numberRow.addView(cpsView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        numberRow.addView(text("CPS", 11f, GlassPalette.MUTED, true).apply {
            letterSpacing = 0.10f
            setPadding(0, 0, 0, dp(7))
        })
        speedPanel.addView(numberRow)
        cpsDetailView = text("", 10f, MUTED).apply { setPadding(0, dp(2), 0, dp(4)) }
        speedPanel.addView(cpsDetailView)

        cpsSeek = SeekBar(this).apply {
            max = 29
            progress = currentCps() - 1
            if (Build.VERSION.SDK_INT >= 21) {
                progressTintList = ColorStateList.valueOf(CYAN)
                thumbTintList = ColorStateList.valueOf(YELLOW)
                progressBackgroundTintList = ColorStateList.valueOf(GlassPalette.ACCENT_DARK)
            }
            setPadding(0, 0, 0, 0)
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
        speedPanel.addView(cpsSeek, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(38)
        ).apply { topMargin = dp(4) })

        val scale = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scale.addView(text("01", 8f, MUTED, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        scale.addView(text("30", 8f, MUTED, true))
        speedPanel.addView(scale)

        speedPanel.addView(divider(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(15); bottomMargin = dp(8) })

        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val autoText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        autoText.addView(text("AUTO RATE", 10f, PAPER, true).apply { letterSpacing = 0.07f })
        autoText.addView(text("Ajuste conservador según callbacks", 9f, MUTED).apply {
            setPadding(0, dp(3), 0, 0)
        })
        autoRow.addView(autoText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        adaptiveSwitch = Switch(this).apply {
            text = ""
            isChecked = prefs.getBoolean("adaptive_enabled", false)
            if (Build.VERSION.SDK_INT >= 21) {
                thumbTintList = ColorStateList.valueOf(PAPER)
                trackTintList = ColorStateList.valueOf(GlassPalette.ACCENT_DARK)
            }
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
        autoRow.addView(adaptiveSwitch)
        speedPanel.addView(autoRow)
        adaptiveHint = text("", 9f, MUTED).apply {
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(9), 0, 0)
        }
        speedPanel.addView(adaptiveHint)
        root.addView(speedPanel, sectionMargins())
        updateCpsLabel(currentCps())
        updateAdaptiveHint()

        // Flat action surfaces, one emphasized action only.
        val actions = panel()
        actions.addView(sectionLabel("02", "CONTROLES"))
        val start = actionButton("INICIAR", GlassPalette.PAPER, GlassPalette.INK) { sendCommand("start") }
        actions.addView(start, fullWidth(dp(46)).apply { topMargin = dp(13) })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        actionRow.addView(actionButton("PAUSAR", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) { sendCommand("pause") }, halfWidth(dp(42)))
        actionRow.addView(actionButton("REANUDAR", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) { sendCommand("resume") }, halfWidth(dp(42), dp(7)))
        actionRow.addView(actionButton("DETENER", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) { sendCommand("stop") }, halfWidth(dp(42), dp(7)))
        actions.addView(actionRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ).apply { topMargin = dp(7) })
        root.addView(actions, sectionMargins())

        // Diagnostics explain whether the pauses occur inside Android's gesture pipeline.
        val diagnostics = panel()
        diagnostics.addView(sectionLabel("03", "DIAGNÓSTICO ANDROID"))
        val metricGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val topMetrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val completedCell = metricCell("GESTOS OK", "0")
        completedMetric = completedCell.second
        topMetrics.addView(completedCell.first, halfWidth(ViewGroup.LayoutParams.WRAP_CONTENT))
        val rateCell = metricCell("CPS EFECTIVOS", "0.0")
        rateMetric = rateCell.second
        topMetrics.addView(rateCell.first, halfWidth(ViewGroup.LayoutParams.WRAP_CONTENT, dp(8)))
        metricGrid.addView(topMetrics)
        metricGrid.addView(divider(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(12); bottomMargin = dp(10) })
        val bottomMetrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val callbackCell = metricCell("CALLBACK MEDIO", "0 ms")
        callbackMetric = callbackCell.second
        bottomMetrics.addView(callbackCell.first, halfWidth(ViewGroup.LayoutParams.WRAP_CONTENT))
        val gapCell = metricCell("MAYOR HUECO", "0 ms")
        gapMetric = gapCell.second
        bottomMetrics.addView(gapCell.first, halfWidth(ViewGroup.LayoutParams.WRAP_CONTENT, dp(8)))
        metricGrid.addView(bottomMetrics)
        diagnostics.addView(metricGrid, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(15) })
        diagnostics.addView(text(
            "RUST CORE / ANDROID GESTURE BRIDGE. La finalización de Android no confirma la recepción de la app destino.",
            9f, MUTED
        ).apply { setPadding(0, dp(12), 0, 0) })
        root.addView(diagnostics, sectionMargins())

        // Compact overlay launcher and explicit permission state.
        val tools = panel()
        tools.addView(sectionLabel("04", "HERRAMIENTAS"))
        tools.addView(text(
            "MODO GLOBAL: los toques se envían a cualquier app. Mantén el panel visible y pausa antes de usar el teléfono normalmente.",
            10f, MUTED
        ).apply { setPadding(0, dp(7), 0, dp(12)) })
        tools.addView(actionButton("ABRIR PANEL FLOTANTE", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) { startOverlay() })
        permissionsView = text("", 9f, MUTED).apply {
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(0, dp(13), 0, dp(8))
        }
        tools.addView(permissionsView)
        tools.addView(actionButton("PERMISO DE VENTANA", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else toast("El permiso ya está activo.")
        })
        tools.addView(actionButton("CONFIGURAR ACCESIBILIDAD", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, fullWidth(dp(39)).apply { topMargin = dp(6) })
        root.addView(tools, sectionMargins())

        // Explicit local research entry point. This Activity has no production controls.
        val research = panel()
        research.addView(sectionLabel("05", "INVESTIGACIÓN LOCAL"))
        research.addView(text(
            "Evalúa el detector local con secuencias sintéticas reproducibles. Sin TikTok, sin red y sin interacción con el motor de gestos.",
            10f, MUTED
        ).apply { setPadding(0, dp(8), 0, dp(12)) })
        research.addView(actionButton("ABRIR LABORATORIO LOCAL", GlassPalette.SURFACE_RAISED, GlassPalette.PAPER) {
            startActivity(Intent(this, ResearchLabActivity::class.java))
        }, fullWidth(dp(44)))
        root.addView(research, sectionMargins())

        root.addView(text(
            "LIVETAP  /  PIXEL 3D GLASS",
            8f, GlassPalette.MUTED, true
        ).apply {
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        })
        refreshPermissions()
    }

    private fun renderStatus(state: String) {
        statusView.text = state
        val color = when (state) {
            "ACTIVO GLOBAL" -> GlassPalette.ACTIVE
            "PAUSADO" -> GlassPalette.PAUSED
            "ACCESIBILIDAD OFF" -> GlassPalette.ACCENT_DARK
            else -> MUTED
        }
        statusView.setTextColor(if (state == "ACTIVO GLOBAL") GlassPalette.ACTIVE else PAPER)
        statusDot.background = pixel(color, GlassPalette.EDGE, GlassPalette.SHADOW)
    }

    private fun sectionLabel(index: String, title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(text(index, 9f, GlassPalette.MUTED, true).apply { typeface = Typeface.MONOSPACE })
        addView(text(title, 10f, MUTED, true).apply {
            letterSpacing = 0.11f
            setPadding(dp(10), 0, 0, 0)
        })
    }

    private fun metricCell(label: String, value: String): Pair<View, TextView> {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(10), dp(8), dp(10))
            background = PixelArtDrawable(
                GlassPalette.SURFACE_RAISED,
                GlassPalette.HAIRLINE,
                GlassPalette.SHADOW,
                dp(2)
            )
        }
        cell.addView(text(label, 8f, MUTED, true).apply { letterSpacing = 0.08f })
        val valueView = text(value, 20f, PAPER, false).apply {
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setPadding(0, dp(7), 0, 0)
        }
        cell.addView(valueView)
        return cell to valueView
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = pixel(SURFACE, GlassPalette.EDGE, GlassPalette.SHADOW)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("monospace", Typeface.BOLD)
        }

    private fun actionButton(label: String, fill: Int, foreground: Int, click: () -> Unit) =
        TextView(this).apply {
            text = label
            textSize = 10f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(foreground)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isClickable = true
            isFocusable = true
            background = GlassButtonStyle.create(fill, dp(3))
            setPadding(dp(12), 0, dp(12), 0)
            minHeight = dp(44)
            setOnClickListener { click() }
        }

    private fun divider() = View(this).apply { setBackgroundColor(HAIRLINE) }

    private fun pixel(fill: Int, edge: Int, shadow: Int) =
        PixelArtDrawable(fill, edge, shadow, dp(3))

    private fun pixelEdge(fill: Int) = GlassPalette.EDGE

    private fun sectionAccent(index: String) = GlassPalette.MUTED

    private fun solid(color: Int, radius: Int) = pixel(color, pixelEdge(color), PURPLE)

    private fun outlined(color: Int, radius: Int, stroke: Int) = pixel(color, stroke, PURPLE)

    private fun fullWidth(height: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)

    private fun halfWidth(height: Int, left: Int = 0) =
        LinearLayout.LayoutParams(0, height, 1f).apply { leftMargin = left }

    private fun sectionMargins() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(14) }

    private fun refreshPermissions() {
        val overlay = if (Settings.canDrawOverlays(this)) "VENTANA FLOTANTE  /  ACTIVA" else "VENTANA FLOTANTE  /  PENDIENTE"
        val accessibility = if (isAccessibilityEnabled()) "ACCESIBILIDAD  /  ACTIVA" else "ACCESIBILIDAD  /  PENDIENTE"
        permissionsView.text = "$overlay\n$accessibility"
        permissionsView.setTextColor(
            if (Settings.canDrawOverlays(this) && isAccessibilityEnabled()) GlassPalette.ACTIVE else GlassPalette.MUTED
        )
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, TapAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun currentCps() = prefs.getInt("cps", 10).coerceIn(1, 30)

    private fun updateCpsLabel(cps: Int) {
        val adaptive = prefs.getBoolean("adaptive_enabled", false)
        cpsView.text = if (adaptive) "AUTO" else cps.toString()
        cpsDetailView.text = if (adaptive) {
            "Límite automático: ${minOf(cps, RustTapEngine.MAX_ADAPTIVE_CPS)} CPS"
        } else {
            "Un toque cada ${1000 / cps} ms · ajuste manual"
        }
    }

    private fun updateAdaptiveHint() {
        val adaptive = prefs.getBoolean("adaptive_enabled", false)
        adaptiveHint.text = when {
            adaptive -> "Ajuste de velocidad en Rust. Tope automático: 20 CPS."
            currentCps() > 20 -> "Velocidad manual alta. Mantén el panel a mano para pausar."
            else -> "MODO GLOBAL: el marcador actúa en cualquier app mientras la sesión esté activa."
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
        sendBroadcast(
            Intent(TapAccessibilityService.ACTION_CONTROL)
                .setPackage(packageName)
                .putExtra("command", command)
        )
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
            toast("Panel flotante abierto.")
        } catch (error: Exception) {
            toast("No se pudo abrir el panel: " + error.javaClass.simpleName)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private val BG = GlassPalette.BACKGROUND
        private val SURFACE = GlassPalette.SURFACE
        private val SURFACE_2 = GlassPalette.SURFACE_RAISED
        private val PAPER = GlassPalette.PAPER
        private val INK = GlassPalette.INK
        private val MUTED = GlassPalette.MUTED
        private val HAIRLINE = GlassPalette.HAIRLINE
        private val ACID = GlassPalette.ACCENT
        private val CYAN = GlassPalette.ACCENT
        private val MAGENTA = GlassPalette.ACCENT_DARK
        private val YELLOW = GlassPalette.ACCENT
        private val ORANGE = GlassPalette.ACCENT_DARK
        private val GREEN = GlassPalette.ACTIVE
        private val PURPLE = GlassPalette.SHADOW
    }
}
