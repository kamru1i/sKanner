package me.kamrulislam.skanner.camera

import me.kamrulislam.skanner.cv.FilterSettings
import me.kamrulislam.skanner.cv.NormPoint
import me.kamrulislam.skanner.cv.NormalizedQuad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TiltAndFilterMathTest {

    @Test
    fun flatTable_detectsTableModeAndLevel() {
        val state = TiltCalculator.compute(gx = 0f, gy = 0f, gz = 9.81f)
        assertEquals(ScanSurfaceMode.TABLE, state.surfaceMode)
        assertTrue(state.isLevel)
        assertEquals(0f, state.totalTiltDeg, 0.2f)
    }

    @Test
    fun uprightPortraitWall_detectsWallModeAndLevel() {
        val state = TiltCalculator.compute(gx = 0f, gy = 9.81f, gz = 0.2f)
        assertEquals(ScanSurfaceMode.WALL, state.surfaceMode)
        assertTrue("Expected nearly level wall roll, got ${state.wallRollDeg}", abs(state.wallRollDeg) < 0.5f)
        assertTrue("Upright wall scan should be level for auto-capture", state.isLevel)
    }

    @Test
    fun crookedWallHold_detectsNotLevel() {
        val state = TiltCalculator.compute(gx = 2.5f, gy = 9.5f, gz = 0.1f)
        assertEquals(ScanSurfaceMode.WALL, state.surfaceMode)
        assertTrue("Expected noticeable wall roll > 10 deg, got ${state.wallRollDeg}", abs(state.wallRollDeg) > 10f)
        assertFalse(state.isLevel)
    }

    @Test
    fun landscapeUprightWall_detectsWallModeAndLevel() {
        val state = TiltCalculator.compute(gx = 9.8f, gy = 0.1f, gz = 0.2f)
        assertEquals(ScanSurfaceMode.WALL, state.surfaceMode)
        assertTrue("Landscape upright wall scan should be level", state.isLevel)
    }

    @Test
    fun hysteresis_holdsPreviousModeInTransitionBand() {
        // |nz| ~ 0.62 lies between 0.56 and 0.68
        val fromTable = TiltCalculator.compute(gx = 0f, gy = 7.8f, gz = 6.2f, previousMode = ScanSurfaceMode.TABLE)
        val fromWall = TiltCalculator.compute(gx = 0f, gy = 7.8f, gz = 6.2f, previousMode = ScanSurfaceMode.WALL)
        assertEquals(ScanSurfaceMode.TABLE, fromTable.surfaceMode)
        assertEquals(ScanSurfaceMode.WALL, fromWall.surfaceMode)
    }

    @Test
    fun rotateClockwiseThenCounterClockwise_restoresOriginalQuad() {
        val original = NormalizedQuad(
            topLeft = NormPoint(0.12f, 0.10f),
            topRight = NormPoint(0.86f, 0.16f),
            bottomRight = NormPoint(0.91f, 0.89f),
            bottomLeft = NormPoint(0.08f, 0.84f),
        )
        val restored = original.rotate90Clockwise().rotate90CounterClockwise()
        assertEquals(original.topLeft.x, restored.topLeft.x, 1e-4f)
        assertEquals(original.topLeft.y, restored.topLeft.y, 1e-4f)
        assertEquals(original.topRight.x, restored.topRight.x, 1e-4f)
        assertEquals(original.topRight.y, restored.topRight.y, 1e-4f)
        assertEquals(original.bottomRight.x, restored.bottomRight.x, 1e-4f)
        assertEquals(original.bottomRight.y, restored.bottomRight.y, 1e-4f)
        assertEquals(original.bottomLeft.x, restored.bottomLeft.x, 1e-4f)
        assertEquals(original.bottomLeft.y, restored.bottomLeft.y, 1e-4f)
    }

    @Test
    fun filterToneOffset_preservesMidGray128Pivot() {
        val settings = FilterSettings(contrast = 1.5f, brightness = 0f)
        val mapped = 1.5f * 128f + settings.toneOffset()
        assertEquals(128f, mapped, 1e-3f)

        val brightened = FilterSettings(contrast = 1.25f, brightness = 15f)
        val mappedBright = 1.25f * 128f + brightened.toneOffset()
        assertEquals(143f, mappedBright, 1e-3f)
    }
}
