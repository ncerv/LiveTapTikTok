package com.ncerv.livetaptiktok

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Explicit research screen. It only invokes LocalAdversarialLab with synthetic data.
 * This Activity has no reference to TapAccessibilityService, RustTapEngine or TikTok.
 */
class ResearchLabActivity : Activity() {
    private lateinit var scenarioPicker: Spinner
    private lateinit var seedInput: EditText
    private lateinit var resultView: TextView
    private lateinit var historyView: TextView
    private val displayDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = GlassPalette.BACKGROUND
        window.navigationBarColor = GlassPalette.BACKGROUND
        window.decorView.systemUiVisibility = 0
        buildScreen()
        renderHistory()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(GlassPalette.BACKGROUND)
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(34))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(text("LIVETAP  /  LOCAL RESEARCH", 9f, GlassPalette.MUTED, true).apply {
            letterSpacing = 0.12f
        })
        root.addView(text("Laboratorio\nlocal adversarial", 29f, GlassPalette.PAPER, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(14))
        })

        val isolation = card("MODO DE INVESTIGACIÓN", "SOLO LOCAL · SOLO DATOS SINTÉTICOS")
        isolation.addView(text(
            "Este módulo ejecuta un detector local versionado sobre secuencias generadas en memoria. No accede a TikTok, red, Accesibilidad, gestos reales ni al motor de producción. Los resultados y el historial permanecen en este dispositivo.",
            11f, GlassPalette.MUTED
        ).apply { setPadding(0, dp(10), 0, 0) })
        root.addView(isolation)

        val config = card("CONFIGURACIÓN DE PRUEBA", "REPRODUCIBILIDAD")
        config.addView(text("Escenario sintético", 10f, GlassPalette.MUTED, true))
        val labels = listOf("Todos los escenarios") + LocalAdversarialLab.scenarios.map { it.name }
        scenarioPicker = Spinner(this).apply {
            adapter = object : ArrayAdapter<String>(
                this@ResearchLabActivity,
                android.R.layout.simple_spinner_item,
                labels
            ) {
                private fun styledRow(convertView: View?, position: Int, dropdown: Boolean): View {
                    val row = (convertView as? TextView) ?: TextView(this@ResearchLabActivity)
                    row.text = getItem(position).orEmpty()
                    row.textSize = 12f
                    row.setTextColor(GlassPalette.PAPER)
                    row.typeface = android.graphics.Typeface.create(
                        "sans-serif-medium",
                        android.graphics.Typeface.NORMAL
                    )
                    row.setPadding(dp(13), dp(12), dp(13), dp(12))
                    row.includeFontPadding = false
                    row.background = if (dropdown) {
                        PixelArtDrawable(
                            GlassPalette.SURFACE_RAISED,
                            GlassPalette.HAIRLINE,
                            GlassPalette.SHADOW,
                            dp(2)
                        )
                    } else null
                    return row
                }

                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    styledRow(convertView, position, false)

                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                    styledRow(convertView, position, true)
            }
            setPadding(dp(9), dp(5), dp(9), dp(5))
            backgroundTintList = android.content.res.ColorStateList.valueOf(GlassPalette.ACCENT)
            setPopupBackgroundDrawable(
                PixelArtDrawable(
                    GlassPalette.SURFACE,
                    GlassPalette.EDGE,
                    GlassPalette.SHADOW,
                    dp(3)
                )
            )
        }
        config.addView(scenarioPicker, fullWidth(dp(48)).apply { topMargin = dp(5) })

        config.addView(text("Semilla reproducible", 10f, GlassPalette.MUTED, true).apply {
            setPadding(0, dp(12), 0, dp(4))
        })
        seedInput = EditText(this).apply {
            setText("20261230")
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            textSize = 14f
            setTextColor(GlassPalette.PAPER)
            setHintTextColor(GlassPalette.MUTED)
            hint = "Semilla"
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GlassButtonStyle.create(GlassPalette.SURFACE_RAISED, dp(3))
        }
        config.addView(seedInput, fullWidth(dp(48)).apply { topMargin = dp(4) })

        val runSelected = button("EJECUTAR SELECCIÓN")
        runSelected.setOnClickListener { executeSelected() }
        config.addView(runSelected, fullWidth(dp(44)).apply { topMargin = dp(14) })
        val runAll = button("EJECUTAR TODOS")
        runAll.setOnClickListener { executeAll() }
        config.addView(runAll, fullWidth(dp(42)).apply { topMargin = dp(7) })
        root.addView(config, sectionMargins())

        val output = card("RESULTADOS", "PREDICCIÓN DEL DETECTOR VS. ETIQUETA REAL SINTÉTICA")
        resultView = text(
            "Todavía no hay ejecuciones en esta sesión. Ejecuta un escenario para calcular las métricas.",
            10f, GlassPalette.MUTED
        ).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = PixelArtDrawable(
                GlassPalette.SURFACE_RAISED, GlassPalette.HAIRLINE, GlassPalette.SHADOW, dp(2)
            )
            textIsSelectable = true
        }
        output.addView(resultView)
        root.addView(output, sectionMargins())

        val history = card("HISTORIAL LOCAL", "ÚLTIMAS 30 EJECUCIONES")
        historyView = text("", 10f, GlassPalette.MUTED).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = PixelArtDrawable(
                GlassPalette.SURFACE_RAISED, GlassPalette.HAIRLINE, GlassPalette.SHADOW, dp(2)
            )
            textIsSelectable = true
        }
        history.addView(historyView)
        val clear = button("BORRAR HISTORIAL")
        clear.setOnClickListener {
            LocalResearchHistory.clear(this)
            renderHistory()
        }
        history.addView(clear, fullWidth(dp(40)).apply { topMargin = dp(12) })
        root.addView(history, sectionMargins())

        root.addView(text(
            "DETECTOR ${LocalAdversarialLab.DETECTOR_VERSION} · GENERADOR SINTÉTICO 1.0\nLa exactitud corresponde exclusivamente a estas muestras artificiales; no describe ni predice sistemas externos.",
            9f, GlassPalette.MUTED
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), 0)
            setLineSpacing(dp(3).toFloat(), 1f)
        })
    }

    private fun executeSelected() {
        val seed = readSeed()
        val index = scenarioPicker.selectedItemPosition
        val run = if (index == 0) LocalAdversarialLab.runAll(seed)
        else LocalAdversarialLab.runScenario(LocalAdversarialLab.scenarios[index - 1].id, seed)
        showRun(run)
    }

    private fun executeAll() = showRun(LocalAdversarialLab.runAll(readSeed()))

    private fun readSeed(): Long = seedInput.text.toString().toLongOrNull() ?: 20261230L

    private fun showRun(run: LocalAdversarialLab.ResearchRun) {
        LocalResearchHistory.save(this, run)
        val scenarioKey = run.scenarioResults.joinToString(",") { it.scenarioId }
        val history = LocalResearchHistory.load(this)
        val previous = history.getOrNull(1)?.takeIf {
            it.scenarioKey == scenarioKey && it.detectorVersion == run.detectorVersion
        }
        val out = StringBuilder()
        out.append("RUN ID      ").append(run.runId).append('\n')
        out.append("FECHA       ").append(displayDate.format(Date(run.executedAtEpochMs))).append('\n')
        out.append("DATASET     ").append(run.scenarioResults.joinToString(",") { it.datasetId }).append('\n')
        out.append("SEED        ").append(run.seed).append('\n')
        out.append("DETECTOR    ").append(run.detectorVersion).append('\n')
        out.append("MUESTRAS    ").append(run.metrics.sampleCount).append('\n')
        out.append("EVENTOS     ").append(run.scenarioResults.sumOf { it.syntheticEvents }).append('\n')
        out.append("DURACIÓN    ").append(run.executionDurationMs).append(" ms\n\n")
        appendMetrics(out, run.metrics)
        out.append("CONSISTENCIA / REPETICIÓN  ").append(percent(run.classificationConsistency)).append("\n\n")
        out.append("POR ESCENARIO\n")
        run.scenarioResults.forEach { result ->
            out.append("\n").append(result.scenarioName).append('\n')
            out.append("test=").append(result.testId).append('\n')
            out.append("dataset=").append(result.datasetId).append('\n')
            out.append("eventos=").append(result.syntheticEvents)
                .append(" · muestras=").append(result.evaluatedSamples).append('\n')
            out.append("TP ").append(result.metrics.truePositive)
                .append("  TN ").append(result.metrics.trueNegative)
                .append("  FP ").append(result.metrics.falsePositive)
                .append("  FN ").append(result.metrics.falseNegative).append('\n')
            out.append("FPR ").append(percent(result.metrics.falsePositiveRate))
                .append("  FNR ").append(percent(result.metrics.falseNegativeRate))
                .append("  F1 ").append(percent(result.metrics.f1)).append('\n')
            out.append("repetibilidad=").append(percent(result.classificationConsistency))
                .append(" · ").append(result.executionDurationMs).append(" ms\n")
            out.append("config=").append(result.configurationMetadata).append('\n')
        }
        if (previous != null) {
            out.append("\nVARIACIÓN VS. EJECUCIÓN ANTERIOR COMPARABLE\n")
            out.append("Precisión: ").append(delta(run.metrics.precision, previous.precision)).append('\n')
            out.append("Recall:    ").append(delta(run.metrics.recall, previous.recall)).append('\n')
            out.append("F1:        ").append(delta(run.metrics.f1, previous.f1)).append('\n')
            out.append("Exactitud: ").append(delta(run.metrics.accuracy, previous.accuracy)).append('\n')
            out.append("(Misma selección de escenarios y versión del detector.)")
        } else if (history.size > 1) {
            out.append("\nSIN BASELINE COMPARABLE\n")
            out.append("La ejecución anterior usó otros escenarios o una versión distinta del detector.")
        }
        resultView.text = out.toString()
        renderHistory()
    }

    private fun appendMetrics(out: StringBuilder, metrics: LocalAdversarialLab.ConfusionMatrix) {
        out.append("MATRIZ DE CONFUSIÓN\n")
        out.append("TP ").append(metrics.truePositive)
            .append("  TN ").append(metrics.trueNegative)
            .append("  FP ").append(metrics.falsePositive)
            .append("  FN ").append(metrics.falseNegative).append('\n')
        out.append("Precisión  ").append(percent(metrics.precision)).append('\n')
        out.append("Recall     ").append(percent(metrics.recall)).append('\n')
        out.append("F1         ").append(percent(metrics.f1)).append('\n')
        out.append("Exactitud  ").append(percent(metrics.accuracy)).append('\n')
        out.append("FPR        ").append(percent(metrics.falsePositiveRate)).append('\n')
        out.append("FNR        ").append(percent(metrics.falseNegativeRate)).append('\n')
        out.append("Detectadas ").append(metrics.detectedSyntheticSequences)
            .append("  Perdidas ").append(metrics.missedSyntheticSequences).append('\n')
    }

    private fun renderHistory() {
        val entries = LocalResearchHistory.load(this)
        historyView.text = if (entries.isEmpty()) "Sin ejecuciones guardadas."
        else entries.take(8).joinToString("\n\n") { entry ->
            "${displayDate.format(Date(entry.timestamp))}  #${entry.runId}\n" +
                "${entry.detectorVersion} · semilla ${entry.seed} · ${entry.scenarioKey}\n" +
                "${entry.scenarios} escenarios · ${entry.samples} muestras\n" +
                "TP ${entry.tp} TN ${entry.tn} FP ${entry.fp} FN ${entry.fn}\n" +
                "Prec ${percent(entry.precision)} · Rec ${percent(entry.recall)} · F1 ${percent(entry.f1)} · Acc ${percent(entry.accuracy)}"
        }
    }

    private fun percent(value: Double?): String =
        value?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "N/D"

    private fun delta(current: Double?, prior: Double?): String {
        if (current == null || prior == null) return "N/D"
        return String.format(Locale.US, "%+.1f pp", (current - prior) * 100.0)
    }

    private fun card(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = PixelArtDrawable(GlassPalette.SURFACE, GlassPalette.EDGE, GlassPalette.SHADOW, dp(4))
        addView(text(title, 10f, GlassPalette.PAPER, true).apply { letterSpacing = 0.08f })
        addView(text(subtitle, 8f, GlassPalette.MUTED, true).apply {
            letterSpacing = 0.06f
            setPadding(0, dp(3), 0, 0)
        })
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        }

    private fun button(label: String) = Button(this).apply {
        text = label
        textSize = 10f
        letterSpacing = 0.06f
        isAllCaps = false
        setTextColor(GlassPalette.PAPER)
        background = GlassButtonStyle.create(GlassPalette.SURFACE_RAISED, dp(3))
        stateListAnimator = null
        minHeight = dp(42)
        setPadding(dp(12), dp(2), dp(12), dp(2))
    }

    private fun fullWidth(height: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)

    private fun sectionMargins() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(14) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
