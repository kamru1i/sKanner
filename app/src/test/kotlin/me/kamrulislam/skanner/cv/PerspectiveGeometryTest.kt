package me.kamrulislam.skanner.cv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerspectiveGeometryTest {

    @Test
    fun orderPoints_handlesScrambledPermutations() {
        val tl = NormPoint(0.10f, 0.12f)
        val tr = NormPoint(0.88f, 0.15f)
        val br = NormPoint(0.92f, 0.89f)
        val bl = NormPoint(0.08f, 0.85f)

        val scrambled = listOf(br, tl, bl, tr)
        val ordered = NormalizedQuad.orderPoints(scrambled)

        assertEquals(tl, ordered.topLeft)
        assertEquals(tr, ordered.topRight)
        assertEquals(br, ordered.bottomRight)
        assertEquals(bl, ordered.bottomLeft)
        assertTrue(ordered.isConvex())
    }

    @Test
    fun jsonRoundTrip_preservesCorners() {
        val original = NormalizedQuad(
            topLeft = NormPoint(0.11f, 0.09f),
            topRight = NormPoint(0.89f, 0.13f),
            bottomRight = NormPoint(0.91f, 0.94f),
            bottomLeft = NormPoint(0.07f, 0.90f),
        )
        val json = original.toJson()
        val parsed = NormalizedQuad.fromJson(json)

        assertEquals(original.topLeft.x, parsed.topLeft.x, 1e-4f)
        assertEquals(original.topLeft.y, parsed.topLeft.y, 1e-4f)
        assertEquals(original.topRight.x, parsed.topRight.x, 1e-4f)
        assertEquals(original.bottomRight.y, parsed.bottomRight.y, 1e-4f)
        assertEquals(original.bottomLeft.x, parsed.bottomLeft.x, 1e-4f)
    }

    @Test
    fun estimateTrueAspectRatio_supportsPresetsAndTiltedQuad() {
        val quad = NormalizedQuad(
            topLeft = NormPoint(0.20f, 0.18f),
            topRight = NormPoint(0.80f, 0.18f),
            bottomRight = NormPoint(0.90f, 0.88f),
            bottomLeft = NormPoint(0.10f, 0.88f),
        )

        val a4Ratio = PerspectiveGeometry.estimateTrueAspectRatio(quad, 3000.0, 4000.0, AspectPreset.A4)
        assertEquals(PerspectiveGeometry.A4_RATIO, a4Ratio, 0.01f)

        val idQuad = NormalizedQuad(
            topLeft = NormPoint(0.10f, 0.30f),
            topRight = NormPoint(0.90f, 0.30f),
            bottomRight = NormPoint(0.92f, 0.65f),
            bottomLeft = NormPoint(0.08f, 0.65f),
        )
        val idRatio = PerspectiveGeometry.estimateTrueAspectRatio(idQuad, 4000.0, 3000.0, AspectPreset.ID_CARD)
        assertEquals(PerspectiveGeometry.ID_CARD_RATIO, idRatio, 0.02f)

        val autoRatio = PerspectiveGeometry.estimateTrueAspectRatio(quad, 3000.0, 4000.0, AspectPreset.AUTO_TRUE)
        assertTrue("Expected finite portrait-ish ratio, got $autoRatio", autoRatio.isFinite() && autoRatio in 0.3f..1.5f)
    }

    @Test
    fun concaveQuad_isDetectedCorrectly() {
        val concave = NormalizedQuad(
            topLeft = NormPoint(0.1f, 0.1f),
            topRight = NormPoint(0.9f, 0.1f),
            bottomRight = NormPoint(0.4f, 0.4f),
            bottomLeft = NormPoint(0.1f, 0.9f),
        )
        assertFalse(concave.isConvex())
    }
}
