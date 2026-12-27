package me.kamrulislam.skanner.cv

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.pow

enum class FilterType(val displayName: String) {
    MAGIC_COLOR("Magic Color"),
    AUTO_ENHANCE("Auto Enhance"),
    CRISP_BW("Crisp B&W"),
    GRAYSCALE_PRO("Grayscale Pro"),
    LIGHTEN("Lighten"),
    ORIGINAL("Original"),
}

data class FilterSettings(
    val filterType: FilterType = FilterType.MAGIC_COLOR,
    val brightness: Float = 0f, // -50f .. +50f
    val contrast: Float = 1.0f, // 0.5f .. 2.0f
    val sharpness: Float = 35f, // 0f .. 100f
)

/**
 * Non-destructive CamScanner-style document enhancement filters powered by OpenCV.
 * Shadow removal operates exclusively on the LAB L-channel so colored stamps,
 * signatures, and highlights preserve natural chroma instead of turning washed out.
 */
object DocumentFilters {

    fun apply(source: Bitmap, settings: FilterSettings): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Mat().use { rgba ->
            Utils.bitmapToMat(source, rgba)
            Mat().use { rgb ->
                Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                Mat().use { filtered ->
                    when (settings.filterType) {
                        FilterType.ORIGINAL -> rgb.copyTo(filtered)
                        FilterType.AUTO_ENHANCE -> applyAutoEnhance(rgb, filtered)
                        FilterType.MAGIC_COLOR -> applyMagicColor(rgb, filtered)
                        FilterType.CRISP_BW -> applyCrispBw(rgb, filtered)
                        FilterType.GRAYSCALE_PRO -> applyGrayscalePro(rgb, filtered)
                        FilterType.LIGHTEN -> applyLighten(rgb, filtered)
                    }

                    // Apply user brightness / contrast sliders
                    if (settings.contrast != 1.0f || settings.brightness != 0f) {
                        filtered.convertTo(
                            filtered,
                            -1,
                            settings.contrast.toDouble(),
                            settings.brightness.toDouble(),
                        )
                    }

                    // Apply user unsharp mask
                    val sharpAmount = (settings.sharpness / 100.0) * 1.1
                    if (sharpAmount > 0.04) {
                        applyUnsharp(filtered, sharpAmount, sigma = 1.0)
                    }

                    Mat().use { outRgba ->
                        Imgproc.cvtColor(filtered, outRgba, Imgproc.COLOR_RGB2RGBA)
                        Utils.matToBitmap(outRgba, result)
                    }
                }
            }
        }
        return result
    }

    /**
     * Estimates smooth paper illumination from the L-channel via downscaled morphological dilation
     * + Gaussian smoothing, then divides L by the background map while keeping A/B chroma intact.
     */
    private fun normalizeIlluminationOnL(lChannel: Mat, dstL: Mat) {
        val fullSize = lChannel.size()
        val scale = 0.25
        val smallSize = Size(
            max(16.0, fullSize.width * scale),
            max(16.0, fullSize.height * scale),
        )
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(21.0, 21.0))
        try {
            Mat().use { small ->
                Imgproc.resize(lChannel, small, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
                Mat().use { dilated ->
                    Imgproc.dilate(small, dilated, kernel)
                    Mat().use { bgSmall ->
                        Imgproc.GaussianBlur(dilated, bgSmall, Size(15.0, 15.0), 0.0)
                        // Prevent division by near-zero dark regions
                        Core.max(bgSmall, Scalar(30.0), bgSmall)
                        Mat().use { bgFull ->
                            Imgproc.resize(bgSmall, bgFull, fullSize, 0.0, 0.0, Imgproc.INTER_CUBIC)
                            Core.divide(lChannel, bgFull, dstL, 255.0)
                        }
                    }
                }
            }
        } finally {
            kernel.release()
        }
    }

    private fun applyAutoEnhance(rgb: Mat, dst: Mat) {
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val channels = ArrayList<Mat>(3)
            Core.split(lab, channels)
            channels.useAll { ch ->
                Mat().use { normL ->
                    normalizeIlluminationOnL(ch[0], normL)
                    val clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
                    clahe.apply(normL, ch[0])
                    Core.merge(ch, lab)
                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                }
            }
        }
        applyUnsharp(dst, amount = 0.45, sigma = 1.0)
    }

    private fun applyMagicColor(rgb: Mat, dst: Mat) {
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val channels = ArrayList<Mat>(3)
            Core.split(lab, channels)
            channels.useAll { ch ->
                Mat().use { normL ->
                    normalizeIlluminationOnL(ch[0], normL)

                    // Stretch top ~12% paper brightness to pure white (255) and deepen dark ink
                    val (lowCut, highCut) = computePercentiles(normL, lowPct = 0.02, highPct = 0.88)
                    val span = (highCut - lowCut).coerceAtLeast(35.0)
                    val alpha = 255.0 / span
                    val beta = -lowCut * alpha
                    normL.convertTo(ch[0], CvType.CV_8UC1, alpha, beta)

                    // Mild chroma boost (+18%) around neutral 128 in A & B so ink & stamps pop
                    boostNeutralCenteredChannel(ch[1], 1.18)
                    boostNeutralCenteredChannel(ch[2], 1.18)

                    Core.merge(ch, lab)
                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                }
            }
        }
        applyUnsharp(dst, amount = 0.65, sigma = 1.0)
    }

    private fun applyCrispBw(rgb: Mat, dst: Mat) {
        Mat().use { gray ->
            Mat().use { lab ->
                Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
                val ch = ArrayList<Mat>(3)
                Core.split(lab, ch)
                ch.useAll { list ->
                    normalizeIlluminationOnL(list[0], gray)
                }
            }
            Mat().use { denoised ->
                Imgproc.medianBlur(gray, denoised, 3)
                Mat().use { bw ->
                    val blockSize = (max(gray.cols(), gray.rows()) / 70).let {
                        val odd = if (it % 2 == 0) it + 1 else it
                        odd.coerceIn(21, 51)
                    }
                    Imgproc.adaptiveThreshold(
                        denoised,
                        bw,
                        255.0,
                        Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                        Imgproc.THRESH_BINARY,
                        blockSize,
                        11.0,
                    )
                    Imgproc.cvtColor(bw, dst, Imgproc.COLOR_GRAY2RGB)
                }
            }
        }
    }

    private fun applyGrayscalePro(rgb: Mat, dst: Mat) {
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val ch = ArrayList<Mat>(3)
            Core.split(lab, ch)
            ch.useAll { list ->
                Mat().use { normL ->
                    normalizeIlluminationOnL(list[0], normL)
                    Mat().use { eq ->
                        val clahe = Imgproc.createCLAHE(2.2, Size(8.0, 8.0))
                        clahe.apply(normL, eq)
                        Imgproc.cvtColor(eq, dst, Imgproc.COLOR_GRAY2RGB)
                    }
                }
            }
        }
        applyUnsharp(dst, amount = 0.4, sigma = 1.0)
    }

    private fun applyLighten(rgb: Mat, dst: Mat) {
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val ch = ArrayList<Mat>(3)
            Core.split(lab, ch)
            ch.useAll { list ->
                Mat().use { normL ->
                    normalizeIlluminationOnL(list[0], normL)
                    // Gamma lift (0.72) keeps dim receipts & glossy paper readable without crushing color
                    val lut = Mat(1, 256, CvType.CV_8UC1)
                    try {
                        val table = ByteArray(256)
                        for (i in 0..255) {
                            val lifted = ((i / 255.0).pow(0.72) * 255.0).coerceIn(0.0, 255.0)
                            table[i] = lifted.toInt().toByte()
                        }
                        lut.put(0, 0, table)
                        Core.LUT(normL, lut, list[0])
                    } finally {
                        lut.release()
                    }
                    Core.merge(ch, lab)
                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                }
            }
        }
    }

    private fun boostNeutralCenteredChannel(channel: Mat, factor: Double) {
        Mat().use { f ->
            channel.convertTo(f, CvType.CV_32FC1)
            Core.subtract(f, Scalar(128.0), f)
            Core.multiply(f, Scalar(factor), f)
            Core.add(f, Scalar(128.0), f)
            f.convertTo(channel, CvType.CV_8UC1)
        }
    }

    private fun applyUnsharp(srcDst: Mat, amount: Double, sigma: Double) {
        Mat().use { blur ->
            Imgproc.GaussianBlur(srcDst, blur, Size(0.0, 0.0), sigma)
            Core.addWeighted(srcDst, 1.0 + amount, blur, -amount, 0.0, srcDst)
        }
    }

    private fun computePercentiles(gray: Mat, lowPct: Double, highPct: Double): Pair<Double, Double> {
        val hist = Mat()
        val mask = Mat()
        try {
            val histSize = org.opencv.core.MatOfInt(256)
            val ranges = org.opencv.core.MatOfFloat(0f, 256f)
            val channels = org.opencv.core.MatOfInt(0)
            try {
                Imgproc.calcHist(listOf(gray), channels, mask, hist, histSize, ranges)
            } finally {
                histSize.release()
                ranges.release()
                channels.release()
            }
            val total = gray.total().toDouble().coerceAtLeast(1.0)
            val lowTarget = total * lowPct
            val highTarget = total * highPct
            var cum = 0.0
            var lowVal = 0.0
            var highVal = 255.0
            var foundLow = false
            for (i in 0..255) {
                cum += hist.get(i, 0)[0]
                if (!foundLow && cum >= lowTarget) {
                    lowVal = i.toDouble()
                    foundLow = true
                }
                if (cum >= highTarget) {
                    highVal = i.toDouble()
                    break
                }
            }
            return lowVal to highVal
        } finally {
            hist.release()
            mask.release()
        }
    }
}
