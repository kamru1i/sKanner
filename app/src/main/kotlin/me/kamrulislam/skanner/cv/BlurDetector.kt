package me.kamrulislam.skanner.cv

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Rect
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BlurStatus(val label: String) {
    HOLD_STEADY("Hold steady"),
    STEP_BACK_FOR_SHARP_EDGES("Step slightly back for sharper edges"),
    SHARP_AND_READY("Sharp & Ready"),
}

data class SharpnessReport(
    val centerScore: Double,
    val topLeftScore: Double,
    val topRightScore: Double,
    val bottomLeftScore: Double,
    val bottomRightScore: Double,
    val minCornerScore: Double,
    val cornerRatio: Double,
    val status: BlurStatus,
) {
    val isSharpAndReady: Boolean get() = status == BlurStatus.SHARP_AND_READY
}

/**
 * Pure-Kotlin classifier so threshold rules are directly unit-testable on JVM.
 */
object SharpnessThresholds {
    const val CENTER_SHARP_MIN = 85.0
    const val CORNER_RATIO_MIN = 0.45

    fun classify(centerScore: Double, cornerScores: List<Double>): SharpnessReport {
        val tl = cornerScores.getOrElse(0) { centerScore }
        val tr = cornerScores.getOrElse(1) { centerScore }
        val bl = cornerScores.getOrElse(2) { centerScore }
        val br = cornerScores.getOrElse(3) { centerScore }
        val minCorner = listOf(tl, tr, bl, br).minOrNull() ?: 0.0
        val ratio = (minCorner / max(centerScore, 1.0)).coerceIn(0.0, 2.0)

        val status = when {
            centerScore < CENTER_SHARP_MIN -> BlurStatus.HOLD_STEADY
            ratio < CORNER_RATIO_MIN -> BlurStatus.STEP_BACK_FOR_SHARP_EDGES
            else -> BlurStatus.SHARP_AND_READY
        }
        return SharpnessReport(
            centerScore = centerScore,
            topLeftScore = tl,
            topRightScore = tr,
            bottomLeftScore = bl,
            bottomRightScore = br,
            minCornerScore = minCorner,
            cornerRatio = ratio,
            status = status,
        )
    }
}

/**
 * 5-Zone Real-Time Laplacian Variance Analyzer.
 * Samples Center + 4 inset corners inside the detected quad (or central 80% box)
 * so outer table texture never skews corner sharpness metrics.
 */
object BlurDetector {

    fun analyze(grayMat: Mat, quad: NormalizedQuad? = null): SharpnessReport {
        if (grayMat.empty() || grayMat.cols() < 40 || grayMat.rows() < 40) {
            return SharpnessThresholds.classify(0.0, listOf(0.0, 0.0, 0.0, 0.0))
        }
        val activeQuad = quad ?: NormalizedQuad(
            topLeft = NormPoint(0.10f, 0.10f),
            topRight = NormPoint(0.90f, 0.10f),
            bottomRight = NormPoint(0.90f, 0.90f),
            bottomLeft = NormPoint(0.10f, 0.90f),
        )

        // Bilinear sample coordinates inset 14% inside the quad edges
        val sampleCenters = listOf(
            bilinear(activeQuad, 0.50f, 0.50f), // center
            bilinear(activeQuad, 0.14f, 0.14f), // TL
            bilinear(activeQuad, 0.86f, 0.14f), // TR
            bilinear(activeQuad, 0.14f, 0.86f), // BL
            bilinear(activeQuad, 0.86f, 0.86f), // BR
        )

        val w = grayMat.cols()
        val h = grayMat.rows()
        val patchHalfW = max(12, (min(w, h) * 0.085f).roundToInt())
        val patchHalfH = max(12, (min(w, h) * 0.085f).roundToInt())

        val scores = sampleCenters.map { pt ->
            val cx = (pt.x * w).roundToInt()
            val cy = (pt.y * h).roundToInt()
            val x0 = (cx - patchHalfW).coerceIn(0, max(0, w - 16))
            val y0 = (cy - patchHalfH).coerceIn(0, max(0, h - 16))
            val pw = min(patchHalfW * 2, w - x0)
            val ph = min(patchHalfH * 2, h - y0)
            laplacianVariance(grayMat, Rect(x0, y0, pw, ph))
        }

        return SharpnessThresholds.classify(
            centerScore = scores[0],
            cornerScores = scores.subList(1, 5),
        )
    }

    private fun bilinear(q: NormalizedQuad, u: Float, v: Float): NormPoint {
        val topX = q.topLeft.x + (q.topRight.x - q.topLeft.x) * u
        val topY = q.topLeft.y + (q.topRight.y - q.topLeft.y) * u
        val botX = q.bottomLeft.x + (q.bottomRight.x - q.bottomLeft.x) * u
        val botY = q.bottomLeft.y + (q.bottomRight.y - q.bottomLeft.y) * u
        return NormPoint(
            x = (topX + (botX - topX) * v).coerceIn(0f, 1f),
            y = (topY + (botY - topY) * v).coerceIn(0f, 1f),
        )
    }

    private fun laplacianVariance(gray: Mat, rect: Rect): Double {
        if (rect.width < 4 || rect.height < 4) return 0.0
        return Mat(gray, rect).use { roi ->
            Mat().use { lap ->
                Imgproc.Laplacian(roi, lap, CvType.CV_64F)
                val mean = MatOfDouble()
                val std = MatOfDouble()
                try {
                    Core.meanStdDev(lap, mean, std)
                    val s = std.get(0, 0)[0]
                    s * s
                } finally {
                    mean.release()
                    std.release()
                }
            }
        }
    }
}
