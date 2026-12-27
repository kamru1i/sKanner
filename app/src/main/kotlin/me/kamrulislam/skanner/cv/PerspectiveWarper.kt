package me.kamrulislam.skanner.cv

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class AspectPreset(val label: String) {
    AUTO_TRUE("True Ratio"),
    A4("A4"),
    ID_CARD("ID Card"),
    FREE("Free"),
}

/**
 * Pure-Kotlin projective geometry helper to recover true width/height aspect ratio
 * of tilted/foreshortened rectangular documents (Zhang / vanishing-point orthogonality formula).
 */
object PerspectiveGeometry {

    const val A4_RATIO = 210f / 297f        // ~0.707 (portrait)
    const val ID_CARD_RATIO = 85.6f / 53.98f // ~1.586 (landscape ISO/IEC 7810 ID-1)

    fun estimateEuclideanRatio(quad: NormalizedQuad, imgW: Float, imgH: Float): Float {
        fun d(a: NormPoint, b: NormPoint): Float {
            val dx = (a.x - b.x) * imgW
            val dy = (a.y - b.y) * imgH
            return sqrt(dx * dx + dy * dy)
        }
        val maxW = max(d(quad.topLeft, quad.topRight), d(quad.bottomLeft, quad.bottomRight))
        val maxH = max(d(quad.topLeft, quad.bottomLeft), d(quad.topRight, quad.bottomRight))
        return if (maxH < 1f) 1f else (maxW / maxH).coerceIn(0.25f, 4.0f)
    }

    /**
     * Estimates the true rectangular aspect ratio (width / height) of [quad] using pinhole
     * camera orthogonality at principal point (imgW/2, imgH/2), falling back safely to
     * Euclidean edge lengths whenever the shot is nearly fronto-parallel or degenerate.
     */
    fun estimateTrueAspectRatio(
        quad: NormalizedQuad,
        imgW: Double,
        imgH: Double,
        preset: AspectPreset = AspectPreset.AUTO_TRUE,
    ): Float {
        val euclid = estimateEuclideanRatio(quad, imgW.toFloat(), imgH.toFloat())
        return when (preset) {
            AspectPreset.A4 -> if (euclid > 1f) 1f / A4_RATIO else A4_RATIO
            AspectPreset.ID_CARD -> if (euclid < 1f) 1f / ID_CARD_RATIO else ID_CARD_RATIO
            AspectPreset.FREE -> euclid
            AspectPreset.AUTO_TRUE -> recoverProjectiveRatio(quad, imgW, imgH, euclid)
        }
    }

    private fun recoverProjectiveRatio(
        quad: NormalizedQuad,
        imgW: Double,
        imgH: Double,
        fallback: Float,
    ): Float {
        val u0 = imgW * 0.5
        val v0 = imgH * 0.5
        // Pinhole homogeneous vectors for the 4 corners relative to principal point
        fun p(n: NormPoint) = doubleArrayOf(n.x * imgW - u0, n.y * imgH - v0, 1.0)
        val p1 = p(quad.topLeft)
        val p2 = p(quad.topRight)
        val p3 = p(quad.bottomLeft)
        val p4 = p(quad.bottomRight)

        // Compute projective scale factors k2, k3 from coplanar parallelogram constraint
        val m11 = p2[0]
        val m12 = p3[0]
        val m13 = -p4[0]
        val m21 = p2[1]
        val m22 = p3[1]
        val m23 = -p4[1]
        val m31 = p2[2]
        val m32 = p3[2]
        val m33 = -p4[2]

        val det = det3(m11, m12, m13, m21, m22, m23, m31, m32, m33)
        if (abs(det) < 1e-6) return fallback

        val k2 = det3(p1[0], m12, m13, p1[1], m22, m23, p1[2], m32, m33) / det
        val k3 = det3(m11, p1[0], m13, m21, p1[1], m23, m31, p1[2], m33) / det
        if (k2 <= 1e-4 || k3 <= 1e-4 || abs(k2 - 1.0) < 0.015 && abs(k3 - 1.0) < 0.015) {
            // Nearly fronto-parallel shot: Euclidean lengths are already very accurate
            return fallback
        }

        // Wait: using standard inverse mapping with n2 = k2*p2 - p1, n3 = k3*p3 - p1
        val n2 = doubleArrayOf(k2 * p2[0] - p1[0], k2 * p2[1] - p1[1], k2 - 1.0)
        val n3 = doubleArrayOf(k3 * p3[0] - p1[0], k3 * p3[1] - p1[1], k3 - 1.0)

        // Solve focal length f^2 from orthogonality: n2 · n3 = 0 => f^2 = -(n2x*n3x + n2y*n3y)/(n2z*n3z)
        val zz = n2[2] * n3[2]
        val fDefault = 0.85 * max(imgW, imgH)
        val fSquared = if (abs(zz) > 1e-6) {
            val candidate = -(n2[0] * n3[0] + n2[1] * n3[1]) / zz
            val minF2 = (0.45 * max(imgW, imgH)).let { it * it }
            val maxF2 = (3.5 * max(imgW, imgH)).let { it * it }
            if (candidate in minF2..maxF2) candidate else fDefault * fDefault
        } else {
            fDefault * fDefault
        }

        val w2 = n2[0] * n2[0] + n2[1] * n2[1] + fSquared * n2[2] * n2[2]
        val h2 = n3[0] * n3[0] + n3[1] * n3[1] + fSquared * n3[2] * n3[2]
        if (w2 <= 1e-6 || h2 <= 1e-6) return fallback

        val recovered = sqrt(w2 / h2).toFloat()
        if (!recovered.isFinite() || recovered !in 0.30f..3.3f) return fallback

        // Reject wild outliers far from Euclidean guess
        if (recovered > fallback * 1.85f || recovered < fallback / 1.85f) return fallback
        return recovered
    }

    private fun det3(
        a: Double, b: Double, c: Double,
        d: Double, e: Double, f: Double,
        g: Double, h: Double, i: Double,
    ): Double = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
}

/**
 * High-resolution perspective dewarp + radial edge-aware sharpening for anti-edge-blur recovery.
 */
object PerspectiveWarper {

    fun warp(
        source: Bitmap,
        quad: NormalizedQuad,
        preset: AspectPreset = AspectPreset.AUTO_TRUE,
        maxLongEdge: Int = 3200,
        cornerRatioHint: Double = 1.0,
    ): Bitmap {
        val imgW = source.width.toDouble()
        val imgH = source.height.toDouble()
        val ordered = NormalizedQuad.orderPoints(quad.asList()).clamped()

        val tl = Point(ordered.topLeft.x * imgW, ordered.topLeft.y * imgH)
        val tr = Point(ordered.topRight.x * imgW, ordered.topRight.y * imgH)
        val br = Point(ordered.bottomRight.x * imgW, ordered.bottomRight.y * imgH)
        val bl = Point(ordered.bottomLeft.x * imgW, ordered.bottomLeft.y * imgH)

        fun dist(a: Point, b: Point) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        val rawW = max(dist(tl, tr), dist(bl, br)).coerceAtLeast(64.0)
        val rawH = max(dist(tl, bl), dist(tr, br)).coerceAtLeast(64.0)

        val trueRatio = PerspectiveGeometry.estimateTrueAspectRatio(ordered, imgW, imgH, preset)
        val baseArea = rawW * rawH
        var targetW = sqrt(baseArea * trueRatio.toDouble())
        var targetH = targetW / trueRatio.toDouble()

        val longEdge = max(targetW, targetH)
        if (longEdge > maxLongEdge) {
            val s = maxLongEdge / longEdge
            targetW *= s
            targetH *= s
        } else if (longEdge < 1200.0 && max(imgW, imgH) >= 1200.0) {
            // Preserve crisp resolution when small regions are zoomed slightly, capped safely
            val s = min(1.5, 1600.0 / longEdge)
            targetW *= s
            targetH *= s
        }

        val outW = targetW.roundToInt().coerceIn(64, maxLongEdge)
        val outH = targetH.roundToInt().coerceIn(64, maxLongEdge)

        return Mat().use { srcMat ->
            Utils.bitmapToMat(source, srcMat)
            MatOfPoint2f(tl, tr, br, bl).use { srcPts ->
                MatOfPoint2f(
                    Point(0.0, 0.0),
                    Point(outW - 1.0, 0.0),
                    Point(outW - 1.0, outH - 1.0),
                    Point(0.0, outH - 1.0),
                ).use { dstPts ->
                    Imgproc.getPerspectiveTransform(srcPts, dstPts).use { transform ->
                        Mat().use { warped ->
                            Imgproc.warpPerspective(
                                srcMat,
                                warped,
                                transform,
                                Size(outW.toDouble(), outH.toDouble()),
                                Imgproc.INTER_CUBIC,
                                Core.BORDER_REPLICATE,
                            )
                            // Gentle post-warp edge-aware unsharp boost (stronger at soft outer edges)
                            applyEdgeAwareSharpen(warped, cornerRatioHint)

                            val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                            Utils.matToBitmap(warped, outBitmap)
                            outBitmap
                        }
                    }
                }
            }
        }
    }

    /**
     * Applies subtle unsharp masking weighted mildly toward outer margins when [cornerRatio]
     * indicates shallower edge sharpness, avoiding ringing/halos on fine text strokes.
     */
    private fun applyEdgeAwareSharpen(rgba: Mat, cornerRatio: Double) {
        // Leave primary noise-gated sharpening to DocumentFilters so JPEGs are never triple-sharpened.
        if (cornerRatio >= 0.65) return
        val edgeBoost = if (cornerRatio < 0.45) 0.22 else 0.12
        Mat().use { blurred ->
            Imgproc.GaussianBlur(rgba, blurred, Size(0.0, 0.0), 1.15)
            Mat().use { crisp ->
                Core.addWeighted(rgba, 1.0 + edgeBoost, blurred, -edgeBoost, 0.0, crisp)
                // Blend outer 20% border stronger than center so edge text matches center text
                val w = rgba.cols()
                val h = rgba.rows()
                val maskSmallW = 64
                val maskSmallH = 64
                Mat(maskSmallH, maskSmallW, CvType.CV_32FC1).use { smallMask ->
                    val data = FloatArray(maskSmallW * maskSmallH)
                    val baseWeight = 0.35f
                    for (y in 0 until maskSmallH) {
                        val ny = (y.toFloat() / (maskSmallH - 1)) * 2f - 1f
                        for (x in 0 until maskSmallW) {
                            val nx = (x.toFloat() / (maskSmallW - 1)) * 2f - 1f
                            val r = sqrt(nx * nx + ny * ny).coerceIn(0f, 1.41f)
                            val wEdge = ((r - 0.35f) / 0.85f).coerceIn(0f, 1f)
                            data[y * maskSmallW + x] = (baseWeight + wEdge * 0.65f).coerceIn(0f, 1f)
                        }
                    }
                    smallMask.put(0, 0, data)
                    Mat().use { fullMask ->
                        Imgproc.resize(smallMask, fullMask, Size(w.toDouble(), h.toDouble()))
                        // Blend via per-pixel alpha inside RGBA space: out = rgba*(1-m) + crisp*m
                        Mat().use { srcF ->
                            Mat().use { crispF ->
                                Mat().use { mask4 ->
                                    rgba.convertTo(srcF, CvType.CV_32FC4)
                                    crisp.convertTo(crispF, CvType.CV_32FC4)
                                    Core.merge(listOf(fullMask, fullMask, fullMask, fullMask), mask4)
                                    Core.subtract(crispF, srcF, crispF)
                                    Core.multiply(crispF, mask4, crispF)
                                    Core.add(srcF, crispF, srcF)
                                    srcF.convertTo(rgba, CvType.CV_8UC4)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
