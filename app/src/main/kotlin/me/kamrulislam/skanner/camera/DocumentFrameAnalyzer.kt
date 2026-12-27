package me.kamrulislam.skanner.camera

import android.graphics.ImageFormat
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import me.kamrulislam.skanner.cv.BlurDetector
import me.kamrulislam.skanner.cv.DocumentQuadDetector
import me.kamrulislam.skanner.cv.NormalizedQuad
import me.kamrulislam.skanner.cv.QuadSmoother
import me.kamrulislam.skanner.cv.SharpnessReport
import me.kamrulislam.skanner.cv.use
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat

data class FrameAnalysisState(
    val detectedQuad: NormalizedQuad? = null,
    val sharpness: SharpnessReport? = null,
    val stableProgress: Float = 0f,
    val isQuadStable: Boolean = false,
)

/**
 * Throttled (~8 FPS) CameraX analyzer combining live quad detection + 5-zone sharpness scoring
 * directly on the Y (luma) plane to minimize CPU and battery usage.
 */
class DocumentFrameAnalyzer(
    private val minIntervalMs: Long = 120L,
    private val onResult: (FrameAnalysisState) -> Unit,
) : ImageAnalysis.Analyzer {

    private val smoother = QuadSmoother(alpha = 0.35f, maxDriftForStable = 0.020f, stableDurationMs = 600L)
    private var lastProcessedMs = 0L

    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProcessedMs < minIntervalMs) {
            image.close()
            return
        }
        lastProcessedMs = now

        try {
            if (image.format != ImageFormat.YUV_420_888 || image.planes.isEmpty()) return
            val lumaMat = extractUprightLumaMat(image) ?: return
            lumaMat.use { gray ->
                val rawQuad = DocumentQuadDetector.detectFromMat(gray, isRgba = false)
                val smooth = smoother.update(rawQuad, nowMs = now)
                val sharpness = BlurDetector.analyze(gray, smooth.quad)
                onResult(
                    FrameAnalysisState(
                        detectedQuad = smooth.quad,
                        sharpness = sharpness,
                        stableProgress = smooth.stableProgress,
                        isQuadStable = smooth.isStable,
                    ),
                )
            }
        } catch (_: Throwable) {
            // Never crash CameraX analysis thread on transient frame conversion errors
        } finally {
            image.close()
        }
    }

    fun resetStability() {
        smoother.reset()
    }

    private fun extractUprightLumaMat(image: ImageProxy): Mat? {
        val plane = image.planes[0]
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val buffer = plane.buffer
        buffer.rewind()

        val lumaBytes = ByteArray(width * height)
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(lumaBytes, 0, minOf(lumaBytes.size, buffer.remaining()))
        } else {
            val rowBuf = ByteArray(rowStride)
            for (row in 0 until height) {
                val copyLen = minOf(rowStride, buffer.remaining())
                if (copyLen <= 0) break
                buffer.get(rowBuf, 0, copyLen)
                val outOffset = row * width
                for (col in 0 until width) {
                    val idx = col * pixelStride
                    if (idx < copyLen) {
                        lumaBytes[outOffset + col] = rowBuf[idx]
                    }
                }
            }
        }

        val rawMat = Mat(height, width, CvType.CV_8UC1)
        rawMat.put(0, 0, lumaBytes)

        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) return rawMat

        return rawMat.use { src ->
            val rotated = Mat()
            when (rotation) {
                90 -> Core.rotate(src, rotated, Core.ROTATE_90_CLOCKWISE)
                180 -> Core.rotate(src, rotated, Core.ROTATE_180)
                270 -> Core.rotate(src, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
                else -> src.copyTo(rotated)
            }
            rotated
        }
    }
}
