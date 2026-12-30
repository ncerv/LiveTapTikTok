package com.ncerv.livetaptiktok

import java.util.UUID
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Self-contained synthetic evaluation harness.
 *
 * It has no Android service, accessibility, network, TikTok, or production-engine
 * dependency. Synthetic sequences are generated in memory and are never exported
 * to the gesture engine.
 */
internal object LocalAdversarialLab {
    const val DETECTOR_VERSION = "local-rules-1.0"
    private const val GENERATOR_VERSION = "synthetic-sequences-1.0"
    private const val SAMPLES_PER_CLASS = 16

    data class Scenario(val id: String, val name: String, val description: String)

    val scenarios = listOf(
        Scenario("regular", "Intervalos regulares", "Secuencias sintéticas con separación estable y controles de referencia."),
        Scenario("volume", "Volumen variable", "Sesiones cortas y largas con diferente cantidad de eventos."),
        Scenario("jitter", "Variación temporal", "Secuencias con dispersión sintética controlada."),
        Scenario("bursts", "Ráfagas", "Grupos sintéticos separados por pausas."),
        Scenario("interruptions", "Interrupciones", "Sesiones divididas por pausas internas."),
        Scenario("noise", "Datos incompletos y ruido", "Muestras con valores atípicos y observaciones omitidas."),
        Scenario("mixed", "Conjunto mixto", "Combinación de tamaños, pausas y variación sintética.")
    )

    data class ConfusionMatrix(
        val truePositive: Int,
        val trueNegative: Int,
        val falsePositive: Int,
        val falseNegative: Int
    ) {
        val sampleCount: Int get() = truePositive + trueNegative + falsePositive + falseNegative
        val predictedPositive: Int get() = truePositive + falsePositive
        val detectedSyntheticSequences: Int get() = predictedPositive
        val missedSyntheticSequences: Int get() = falseNegative
        val precision: Double? get() = ratio(truePositive, truePositive + falsePositive)
        val recall: Double? get() = ratio(truePositive, truePositive + falseNegative)
        val f1: Double?
            get() {
                val p = precision ?: return null
                val r = recall ?: return null
                return if (p + r == 0.0) null else 2.0 * p * r / (p + r)
            }
        val accuracy: Double? get() = ratio(truePositive + trueNegative, sampleCount)
        val falsePositiveRate: Double? get() = ratio(falsePositive, falsePositive + trueNegative)
        val falseNegativeRate: Double? get() = ratio(falseNegative, falseNegative + truePositive)

        private fun ratio(numerator: Int, denominator: Int): Double? =
            if (denominator == 0) null else numerator.toDouble() / denominator

        companion object {
            fun fromLabels(labels: List<Pair<Boolean, Boolean>>): ConfusionMatrix {
                var tp = 0
                var tn = 0
                var fp = 0
                var fn = 0
                labels.forEach { (truth, prediction) ->
                    when {
                        truth && prediction -> tp++
                        !truth && !prediction -> tn++
                        !truth && prediction -> fp++
                        truth && !prediction -> fn++
                    }
                }
                return ConfusionMatrix(tp, tn, fp, fn)
            }

            fun combine(matrices: List<ConfusionMatrix>): ConfusionMatrix =
                ConfusionMatrix(
                    matrices.sumOf { it.truePositive },
                    matrices.sumOf { it.trueNegative },
                    matrices.sumOf { it.falsePositive },
                    matrices.sumOf { it.falseNegative }
                )
        }
    }

    data class ScenarioResult(
        val testId: String,
        val scenarioId: String,
        val scenarioName: String,
        val datasetId: String,
        val configurationMetadata: String,
        val syntheticEvents: Int,
        val evaluatedSamples: Int,
        val executedAtEpochMs: Long,
        val detectorVersion: String,
        val metrics: ConfusionMatrix,
        val classificationConsistency: Double?,
        val executionDurationMs: Long
    )

    data class ResearchRun(
        val runId: String,
        val seed: Long,
        val executedAtEpochMs: Long,
        val detectorVersion: String,
        val scenarioResults: List<ScenarioResult>,
        val metrics: ConfusionMatrix,
        val classificationConsistency: Double?,
        val executionDurationMs: Long
    )

    private data class SyntheticSequence(
        val intervalsMs: List<Long>,
        val groundTruthAutomated: Boolean
    )

    fun runAll(seed: Long): ResearchRun = execute(scenarios, seed)

    fun runScenario(scenarioId: String, seed: Long): ResearchRun {
        val scenario = scenarios.firstOrNull { it.id == scenarioId }
            ?: throw IllegalArgumentException("Unknown synthetic scenario: $scenarioId")
        return execute(listOf(scenario), seed)
    }

    private fun execute(selected: List<Scenario>, seed: Long): ResearchRun {
        require(selected.isNotEmpty()) { "At least one local scenario is required." }
        val started = System.nanoTime()
        val executedAt = System.currentTimeMillis()
        val runId = UUID.randomUUID().toString().replace("-", "").take(12)
        val results = selected.mapIndexed { index, scenario ->
            evaluateScenario(scenario, seed + index * 104_729L, runId)
        }
        val consistencyValues = results.mapNotNull { it.classificationConsistency }
        return ResearchRun(
            runId = runId,
            seed = seed,
            executedAtEpochMs = executedAt,
            detectorVersion = DETECTOR_VERSION,
            scenarioResults = results,
            metrics = ConfusionMatrix.combine(results.map { it.metrics }),
            classificationConsistency = consistencyValues.takeIf { it.isNotEmpty() }?.average(),
            executionDurationMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        )
    }

    private fun evaluateScenario(scenario: Scenario, seed: Long, runId: String): ScenarioResult {
        val started = System.nanoTime()
        val random = Random(seed)
        val dataset = generateDataset(scenario.id, random)
        val labels = dataset.map { sample ->
            sample.groundTruthAutomated to LocalAutomationDetector.predict(sample.intervalsMs)
        }
        // Re-run the exact same sequences to measure deterministic classifier repeatability.
        val secondPass = dataset.map { sample ->
            LocalAutomationDetector.predict(sample.intervalsMs)
        }
        val consistency = if (labels.isEmpty()) null else {
            labels.indices.count { labels[it].second == secondPass[it] }.toDouble() / labels.size
        }
        val matrix = ConfusionMatrix.fromLabels(labels)
        val eventCount = dataset.sumOf { it.intervalsMs.size + 1 }
        val datasetId = "synth-${scenario.id}-$seed-$GENERATOR_VERSION"
        return ScenarioResult(
            testId = "$runId-${scenario.id}",
            scenarioId = scenario.id,
            scenarioName = scenario.name,
            datasetId = datasetId,
            configurationMetadata = "generator=$GENERATOR_VERSION;seed=$seed;positive=$SAMPLES_PER_CLASS;negative=$SAMPLES_PER_CLASS",
            syntheticEvents = eventCount,
            evaluatedSamples = dataset.size,
            executedAtEpochMs = System.currentTimeMillis(),
            detectorVersion = DETECTOR_VERSION,
            metrics = matrix,
            classificationConsistency = consistency,
            executionDurationMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        )
    }

    private fun generateDataset(scenarioId: String, random: Random): List<SyntheticSequence> {
        val samples = ArrayList<SyntheticSequence>(SAMPLES_PER_CLASS * 2)
        repeat(SAMPLES_PER_CLASS) {
            val count = when (scenarioId) {
                "volume" -> 25 + random.nextInt(150)
                "mixed" -> 10 + random.nextInt(170)
                "regular" -> 30 + random.nextInt(45)
                else -> 35 + random.nextInt(70)
            }
            samples += SyntheticSequence(automationPattern(scenarioId, count, random), true)
            samples += SyntheticSequence(humanReference(25 + random.nextInt(90), random), false)
        }
        return samples.shuffled(random)
    }

    private fun automationPattern(id: String, count: Int, random: Random): List<Long> {
        val values = ArrayList<Long>(count + count / 8)
        when (id) {
            "regular", "volume" -> repeat(count) {
                values += (112.0 + gaussian(random) * 1.8).toLong().coerceAtLeast(35L)
            }
            "jitter" -> repeat(count) {
                values += (145.0 + gaussian(random) * 24.0).toLong().coerceAtLeast(35L)
            }
            "bursts" -> repeat(count) { index ->
                values += if (index > 0 && index % 9 == 0) {
                    (850.0 + random.nextDouble() * 450.0).toLong()
                } else {
                    (78.0 + gaussian(random) * 10.0).toLong().coerceAtLeast(35L)
                }
            }
            "interruptions" -> repeat(count) { index ->
                values += if (index > 0 && index % 11 == 0) {
                    (1_600.0 + random.nextDouble() * 2_100.0).toLong()
                } else {
                    (118.0 + gaussian(random) * 3.5).toLong().coerceAtLeast(35L)
                }
            }
            "noise" -> repeat(count) {
                // Missing observations are omitted from the synthetic sequence.
                if (random.nextDouble() < 0.05) return@repeat
                val next = if (random.nextDouble() < 0.09) {
                    420.0 + random.nextDouble() * 1_000.0
                } else {
                    108.0 + gaussian(random) * 7.0
                }
                values += next.toLong().coerceAtLeast(35L)
            }
            "mixed" -> repeat(count) { index ->
                val next = when {
                    index > 0 && index % 17 == 0 -> 1_200.0 + random.nextDouble() * 900.0
                    index % 5 == 0 -> 104.0 + gaussian(random) * 14.0
                    else -> 122.0 + gaussian(random) * 3.0
                }
                values += next.toLong().coerceAtLeast(35L)
            }
            else -> throw IllegalArgumentException("Unknown generator scenario: $id")
        }
        return values
    }

    private fun humanReference(count: Int, random: Random): List<Long> =
        List(count) {
            val logNormal = exp(ln(520.0) + gaussian(random) * 0.48)
            val withPause = if (random.nextDouble() < 0.045) logNormal * 2.2 else logNormal
            withPause.toLong().coerceIn(180L, 4_500L)
        }

    private fun gaussian(random: Random): Double {
        val u1 = (1.0 - random.nextDouble()).coerceAtLeast(1e-12)
        val u2 = random.nextDouble()
        return sqrt(-2.0 * ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }

    /**
     * Versioned local rule detector. It has no production CPS/timing integration.
     * The output is a research prediction, not a verdict about an external service.
     */
    internal object LocalAutomationDetector {
        fun predict(intervals: List<Long>): Boolean {
            if (intervals.size < 8) return false
            val sorted = intervals.sorted()
            val mean = intervals.average().coerceAtLeast(1.0)
            val variance = intervals.map { (it - mean) * (it - mean) }.average()
            val coefficientOfVariation = sqrt(variance) / mean
            val median = sorted[sorted.size / 2].toDouble().coerceAtLeast(1.0)
            val buckets = intervals.groupingBy { it / 20L }.eachCount()
            val repeatRatio = (buckets.values.maxOrNull() ?: 0).toDouble() / intervals.size
            val longPauseRatio = intervals.count { it > median * 3.0 }.toDouble() / intervals.size
            val quickIntervalRatio = intervals.count { it < 180L }.toDouble() / intervals.size

            return (coefficientOfVariation <= 0.075 && repeatRatio >= 0.55 && longPauseRatio < 0.18) ||
                (coefficientOfVariation <= 0.16 && repeatRatio >= 0.72 && longPauseRatio < 0.12) ||
                (coefficientOfVariation <= 0.13 && quickIntervalRatio >= 0.92 && longPauseRatio < 0.04)
        }
    }
}

/** Device-local history. Only aggregate scores are stored; raw synthetic events are discarded. */
internal object LocalResearchHistory {
    private const val PREFS = "local_research_history"
    private const val KEY = "runs"
    private const val MAX_RECORDS = 30

    data class Entry(
        val runId: String, val timestamp: Long, val detectorVersion: String,
        val seed: Long, val scenarioKey: String,
        val scenarios: Int, val samples: Int, val tp: Int, val tn: Int,
        val fp: Int, val fn: Int, val precision: Double?, val recall: Double?,
        val f1: Double?, val accuracy: Double?, val consistency: Double?,
        val durationMs: Long
    )

    fun save(context: android.content.Context, run: LocalAdversarialLab.ResearchRun) {
        val matrix = run.metrics
        val scenarioKey = run.scenarioResults.joinToString(",") { it.scenarioId }
        val line = listOf(
            run.runId, run.executedAtEpochMs.toString(), run.detectorVersion,
            run.seed.toString(), scenarioKey, run.scenarioResults.size.toString(),
            matrix.sampleCount.toString(), matrix.truePositive.toString(),
            matrix.trueNegative.toString(), matrix.falsePositive.toString(),
            matrix.falseNegative.toString(), matrix.precision?.toString() ?: "-",
            matrix.recall?.toString() ?: "-", matrix.f1?.toString() ?: "-",
            matrix.accuracy?.toString() ?: "-",
            run.classificationConsistency?.toString() ?: "-", run.executionDurationMs.toString()
        ).joinToString("|")
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val previous = prefs.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        prefs.edit().putString(KEY, (listOf(line) + previous).take(MAX_RECORDS).joinToString("\n")).apply()
    }

    fun load(context: android.content.Context): List<Entry> {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        return prefs.getString(KEY, "").orEmpty().lineSequence()
            .filter { it.isNotBlank() }.mapNotNull(::parse).toList()
    }

    fun clear(context: android.content.Context) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun parse(line: String): Entry? {
        val p = line.split("|")
        if (p.size != 17) return null
        fun optional(index: Int): Double? = p[index].takeIf { it != "-" }?.toDoubleOrNull()
        return runCatching {
            Entry(
                p[0], p[1].toLong(), p[2], p[3].toLong(), p[4],
                p[5].toInt(), p[6].toInt(), p[7].toInt(), p[8].toInt(),
                p[9].toInt(), p[10].toInt(), optional(11), optional(12),
                optional(13), optional(14), optional(15), p[16].toLong()
            )
        }.getOrNull()
    }
}
