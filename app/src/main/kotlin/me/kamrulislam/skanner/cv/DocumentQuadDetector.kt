package me.kamrulislam.skanner.cv

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Upgraded multi-channel LAB document edge detector.
 * Combining L, A, and B edge gradients allows detecting white paper even on pale/white desks
 * where subtle warm/cool color temperature differences remain visible.
 */
object DocumentQuadDetector {

    private const val PROCESS_MAX_DIM = 640.0
    private const val MIN_AREA_FRACTION = 0.12
    private const val MAX_AREA_FRACTION = 0.98
    private const val MAX_CORNER_COSINE = 0.45

    fun detectFromBitmap(bitmap: Bitmap): NormalizedQuad? {
        Mat().use { rgba ->
            Utils.bitmapToMat(bitmap, rgba)
            return detectFromMat(rgba, isRgba = true)
        }
    }

    /**
     * Detects the dominant convex quadrilateral document boundary in [input].
     * Supports both RGB/RGBA and single-channel grayscale Mats.
     */
    fun detectFromMat(input: Mat, isRgba: Boolean = true): NormalizedQuad? {
        if (input.empty() || input.cols() < 32 || input.rows() < 32) return null

        val origW = input.cols().toDouble()
        val origH = input.rows().toDouble()
        val scale = (PROCESS_MAX_DIM / max(origW, origH)).coerceAtMost(1.0)
        val procSize = Size((origW * scale).coerceAtLeast(32.0), (origH * scale).coerceAtLeast(32.0))

        return Mat().use { resized ->
            Imgproc.resize(input, resized, procSize, 0.0, 0.0, Imgproc.INTER_AREA)

            Mat().use { edgeMap ->
                buildEdgeMap(resized, edgeMap, isRgba)
                findBestQuad(edgeMap)
            }
        }
    }

    private fun buildEdgeMap(resized: Mat, edgeMap: Mat, isRgba: Boolean) {
        val closeKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(11.0, 11.0))
        val dilateKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        try {
            if (resized.channels() >= 3) {
                Mat().use { rgb ->
                    if (isRgba && resized.channels() == 4) {
                        Imgproc.cvtColor(resized, rgb, Imgproc.COLOR_RGBA2RGB)
                    } else if (resized.channels() == 4) {
                        Imgproc.cvtColor(resized, rgb, Imgproc.COLOR_BGRA2RGB)
                    } else {
                        resized.copyTo(rgb)
                    }

                    Mat().use { lab ->
                        Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
                        Mat().use { smoothed ->
                            Imgproc.GaussianBlur(lab, smoothed, Size(5.0, 5.0), 0.0)
                            Mat().use { closed ->
                                // Erase internal text lines while preserving page boundary
                                Imgproc.morphologyEx(smoothed, closed, Imgproc.MORPH_CLOSE, closeKernel)
                                val channels = ArrayList<Mat>(3)
                                Core.split(closed, channels)
                                channels.useAll { chList ->
                                    Mat().use { gradL ->
                                        Mat().use { gradA ->
                                            Mat().use { gradB ->
                                                Mat().use { temp ->
                                                    channelEdge(chList[0], gradL, isChroma = false)
                                                    channelEdge(chList[1], gradA, isChroma = true)
                                                    channelEdge(chList[2], gradB, isChroma = true)
                                                    Core.max(gradL, gradA, temp)
                                                    Core.max(temp, gradB, edgeMap)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Mat().use { smoothed ->
                    Imgproc.GaussianBlur(resized, smoothed, Size(5.0, 5.0), 0.0)
                    Mat().use { closed ->
                        Imgproc.morphologyEx(smoothed, closed, Imgproc.MORPH_CLOSE, closeKernel)
                        channelEdge(closed, edgeMap, isChroma = false)
                    }
                }
            }
            Imgproc.dilate(edgeMap, edgeMap, dilateKernel)
        } finally {
            closeKernel.release()
            dilateKernel.release()
        }
    }

    private fun channelEdge(channel: Mat, dst: Mat, isChroma: Boolean) {
        if (isChroma) {
            // Subtle color temperature borders respond better to Sobel magnitude + threshold
            Mat().use { sx ->
                Mat().use { sy ->
                    Mat().use { ax ->
                        Mat().use { ay ->
                            Mat().use { mag ->
                                Imgproc.Sobel(channel, sx, CvType.CV_16S, 1, 0, 3)
                                Imgproc.Sobel(channel, sy, CvType.CV_16S, 0, 1, 3)
                                Core.convertScaleAbs(sx, ax)
                                Core.convertScaleAbs(sy, ay)
                                Core.addWeighted(ax, 0.5, ay, 0.5, 0.0, mag)
                                Imgproc.threshold(mag, dst, 14.0, 255.0, Imgproc.THRESH_BINARY)
                            }
                        }
                    }
                }
            }
        } else {
            val mean = MatOfDouble()
            val std = MatOfDouble()
            try {
                Core.meanStdDev(channel, mean, std)
                val center = mean.get(0, 0)[0]
                val spread = std.get(0, 0)[0].coerceAtLeast(18.0)
                val lower = (center * 0.35).coerceIn(22.0, 90.0)
                val upper = (lower + spread * 1.4).coerceIn(65.0, 200.0)
                Imgproc.Canny(channel, dst, lower, upper, 3, true)
            } finally {
                mean.release()
                std.release()
            }
        }
    }

    private fun findBestQuad(edgeMap: Mat): NormalizedQuad? {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        val width = edgeMap.cols().toDouble()
        val height = edgeMap.rows().toDouble()
        val frameArea = width * height
        try {
            Imgproc.findContours(
                edgeMap,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE,
            )
            if (contours.isEmpty()) return null

            val sorted = contours
                .map { it to Imgproc.contourArea(it) }
                .filter { it.second >= frameArea * MIN_AREA_FRACTION && it.second <= frameArea * MAX_AREA_FRACTION }
                .sortedByDescending { it.second }
                .take(5)

            for ((contour, _) in sorted) {
                MatOfPoint2f(*contour.toArray()).use { curve ->
                    val peri = Imgproc.arcLength(curve, true)
                    MatOfPoint2f().use { approx ->
                        Imgproc.approxPolyDP(curve, approx, 0.02 * peri, true)
                        if (approx.total() == 4L) {
                            val pts = approx.toArray()
                            val intContour = MatOfPoint(*pts)
                            val convex = try {
                                Imgproc.isContourConvex(intContour)
                            } finally {
                                intContour.release()
                            }
                            if (convex && hasReasonableAngles(pts)) {
                                val normalized = pts.map {
                                    NormPoint((it.x / width).toFloat(), (it.y / height).toFloat()).clamped()
                                }
                                val ordered = NormalizedQuad.orderPoints(normalized)
                                val aspect = estimateBoxAspect(ordered, width.toFloat(), height.toFloat())
                                if (ordered.areaFraction() >= MIN_AREA_FRACTION && aspect in 0.38f..2.6f) {
                                    return ordered
                                }
                            }
                        }
                    }
                }
            }
            return null
        } finally {
            hierarchy.release()
            contours.forEach { it.release() }
        }
    }

    private fun hasReasonableAngles(pts: Array<Point>): Boolean {
        var maxCos = 0.0
        for (i in 0..3) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val dx1 = prev.x - curr.x
            val dy1 = prev.y - curr.y
            val dx2 = next.x - curr.x
            val dy2 = next.y - curr.y
            val denom = sqrt((dx1 * dx1 + dy1 * dy1) * (dx2 * dx2 + dy2 * dy2)) + 1e-9
            val cos = abs((dx1 * dx2 + dy1 * dy2) / denom)
            maxCos = max(maxCos, cos)
        }
        return maxCos < MAX_CORNER_COSINE
    }

    private fun estimateBoxAspect(q: NormalizedQuad, w: Float, h: Float): Float {
        fun dist(a: NormPoint, b: NormPoint): Float {
            val dx = (a.x - b.x) * w
            val dy = (a.y - b.y) * h
            return sqrt(dx * dx + dy * dy)
        }
        val avgW = (dist(q.topLeft, q.topRight) + dist(q.bottomLeft, q.bottomRight)) * 0.5f
        val avgH = (dist(q.topLeft, q.bottomLeft) + dist(q.topRight, q.bottomRight)) * 0.5f
        return if (avgH < 1f) 1f else avgW / avgH
    }
}

/**
 * Exponential Moving Average smoother + stability gate for auto-capture.
 */
class QuadSmoother(
    private val alpha: Float = 0.35f,
    private val maxDriftForStable: Float = 0.018f,
    private val stableDurationMs: Long = 600L,
) {
    private var smoothed: NormalizedQuad? = null
    private var stableSinceMs: Long = 0L
    private var missedFrames: Int = 0

    data class Result(
        val quad: NormalizedQuad?,
        val stableProgress: Float,
        val isStable: Boolean,
    )

    fun update(detected: NormalizedQuad?, nowMs: Long = System.currentTimeMillis()): Result {
        if (detected == null) {
            missedFrames++
            if (missedFrames > 4) {
                smoothed = null
                stableSinceMs = 0L
            } else {
                stableSinceMs = 0L
            }
            return Result(quad = smoothed, stableProgress = 0f, isStable = false)
        }
        missedFrames = 0

        val prev = smoothed
        if (prev == null) {
            smoothed = detected
            stableSinceMs = nowMs
            return Result(quad = detected, stableProgress = 0f, isStable = false)
        }

        val maxDrift = maxCornerDrift(prev, detected)
        val next = NormalizedQuad(
            topLeft = lerp(prev.topLeft, detected.topLeft, alpha),
            topRight = lerp(prev.topRight, detected.topRight, alpha),
            bottomRight = lerp(prev.bottomRight, detected.bottomRight, alpha),
            bottomLeft = lerp(prev.bottomLeft, detected.bottomLeft, alpha),
        )
        smoothed = next

        if (maxDrift <= maxDriftForStable) {
            if (stableSinceMs == 0L) stableSinceMs = nowMs
            val elapsed = (nowMs - stableSinceMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / stableDurationMs.toFloat()).coerceIn(0f, 1f)
            return Result(quad = next, stableProgress = progress, isStable = elapsed >= stableDurationMs)
        } else {
            stableSinceMs = nowMs
            return Result(quad = next, stableProgress = 0f, isStable = false)
        }
    }

    fun reset() {
        smoothed = null
        stableSinceMs = 0L
        missedFrames = 0
    }

    private fun lerp(a: NormPoint, b: NormPoint, t: Float) =
        NormPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun maxCornerDrift(a: NormalizedQuad, b: NormalizedQuad): Float {
        fun d(p1: NormPoint, p2: NormPoint) =
            sqrt((p1.x - p2.x) * (p1.x - p2.x) + (p1.y - p2.y) * (p1.y - p2.y))
        return max(
            max(d(a.topLeft, b.topLeft), d(a.topRight, b.topRight)),
            max(d(a.bottomRight, b.bottomRight), d(a.bottomLeft, b.bottomLeft)),
        )
    }
}
