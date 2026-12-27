package me.kamrulislam.skanner.cv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharpnessScoringTest {

    @Test
    fun lowCenterSharpness_returnsHoldSteady() {
        val report = SharpnessThresholds.classify(centerScore = 42.0, cornerScores = listOf(38.0, 40.0, 39.0, 37.0))
        assertEquals(BlurStatus.HOLD_STEADY, report.status)
        assertFalse(report.isSharpAndReady)
    }

    @Test
    fun sharpCenterWithSoftCorners_promptsStepBack() {
        val report = SharpnessThresholds.classify(centerScore = 180.0, cornerScores = listOf(140.0, 60.0, 120.0, 130.0))
        assertEquals(BlurStatus.STEP_BACK_FOR_SHARP_EDGES, report.status)
        assertTrue(report.cornerRatio < SharpnessThresholds.CORNER_RATIO_MIN)
        assertFalse(report.isSharpAndReady)
    }

    @Test
    fun sharpCenterAndCorners_returnsReady() {
        val report = SharpnessThresholds.classify(centerScore = 160.0, cornerScores = listOf(115.0, 120.0, 98.0, 132.0))
        assertEquals(BlurStatus.SHARP_AND_READY, report.status)
        assertTrue(report.isSharpAndReady)
        assertEquals(98.0, report.minCornerScore, 0.01)
    }
}
