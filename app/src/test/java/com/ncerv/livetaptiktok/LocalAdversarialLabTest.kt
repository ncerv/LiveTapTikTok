package com.ncerv.livetaptiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAdversarialLabTest {
    @Test
    fun everyScenarioHasUniqueIdAndReproducibleDataset() {
        val ids = LocalAdversarialLab.scenarios.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.size >= 6)
        LocalAdversarialLab.scenarios.forEach { scenario ->
            val first = LocalAdversarialLab.runScenario(scenario.id, 20261230L)
            val second = LocalAdversarialLab.runScenario(scenario.id, 20261230L)
            assertEquals(first.scenarioResults.single().datasetId, second.scenarioResults.single().datasetId)
            assertEquals(first.metrics, second.metrics)
        }
    }

    @Test
    fun confusionMatrixAccountsForEverySyntheticSample() {
        val run = LocalAdversarialLab.runAll(20261230L)
        assertEquals(run.metrics.sampleCount, run.scenarioResults.sumOf { it.evaluatedSamples })
        assertEquals(run.metrics.sampleCount, run.metrics.truePositive + run.metrics.trueNegative +
            run.metrics.falsePositive + run.metrics.falseNegative)
        assertTrue(run.metrics.sampleCount > 0)
    }

    @Test
    fun runIdentifierIsUniqueWhileDatasetIdentityIsReproducible() {
        val first = LocalAdversarialLab.runScenario("regular", 99L)
        val second = LocalAdversarialLab.runScenario("regular", 99L)
        assertNotEquals(first.runId, second.runId)
        assertEquals(first.scenarioResults.single().datasetId, second.scenarioResults.single().datasetId)
        assertNotEquals(first.scenarioResults.single().testId, second.scenarioResults.single().testId)
    }

    @Test
    fun metricsAreCalculatedFromGroundTruthAndPredictions() {
        val matrix = LocalAdversarialLab.ConfusionMatrix.fromLabels(
            listOf(true to true, true to true, true to false, false to false, false to false, false to true)
        )
        assertEquals(2, matrix.truePositive)
        assertEquals(2, matrix.trueNegative)
        assertEquals(1, matrix.falsePositive)
        assertEquals(1, matrix.falseNegative)
        assertEquals(2.0 / 3.0, matrix.precision!!, 0.000001)
        assertEquals(2.0 / 3.0, matrix.recall!!, 0.000001)
        assertEquals(2.0 / 3.0, matrix.f1!!, 0.000001)
        assertEquals(4.0 / 6.0, matrix.accuracy!!, 0.000001)
    }
}
