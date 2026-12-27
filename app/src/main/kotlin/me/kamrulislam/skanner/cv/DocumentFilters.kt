package me.kamrulislam.skanner.cv

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class FilterType(val displayName: String) {
    TRUE_SCAN("True Scan"),
    MAGIC_COLOR("Magic Color"),
    AUTO_ENHANCE("Auto Enhance"),
    CRISP_BW("Crisp B&W"),
    GRAYSCALE_PRO("Grayscale Pro"),
    LIGHTEN("Lighten"),
    ORIGINAL("Original"),
}

data class FilterSettings(
    val filterType: FilterType = FilterType.TRUE_SCAN,
    val brightness: Float = 0f,    // -50f .. +50f
    val contrast: Float = 1.0f,    // 0.5f .. 2.0f
    val sharpness: Float = 35f,    // 0f .. 100f
    val shadowClean: Float = 82f,  // 0f .. 100f (controls shadow-to-#FFFFFF wipe strength)
)

/**
 * Non-destructive flatbed-grade document enhancement engine powered by OpenCV.
 *
 * Key upgrades over basic dilation shadow removal:
 *  - Edge-preserving median paper-surface estimation (eliminates dark shadow outline bands
 *    caused by bright-pixel bleed across sharp phone/hand shadows).
 *  - Local LAB A/B chroma background neutralization (removes warm yellow bulb casts and cool
 *    blue shadow tints so blank paper snaps cleanly to pure #FFFFFF while blue pen signatures,
 *    red official stamps, and embedded photos keep authentic color).
 *  - Smooth Hermite S-curve LUT (anti-aliased flatbed-scanner edges instead of jagged 1-bit B&W).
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
                        FilterType.TRUE_SCAN -> applyTrueScan(rgb, filtered, settings.shadowClean)
                        FilterType.MAGIC_COLOR -> applyMagicColor(rgb, filtered, settings.shadowClean)
                        FilterType.AUTO_ENHANCE -> applyAutoEnhance(rgb, filtered, settings.shadowClean)
                        FilterType.CRISP_BW -> applyCrispBw(rgb, filtered)
                        FilterType.GRAYSCALE_PRO -> applyGrayscalePro(rgb, filtered, settings.shadowClean)
                        FilterType.LIGHTEN -> applyLighten(rgb, filtered)
                    }

                    // User brightness / contrast adjustments
                    if (settings.contrast != 1.0f || settings.brightness != 0f) {
                        filtered.convertTo(
                            filtered,
                            -1,
                            settings.contrast.toDouble(),
                            settings.brightness.toDouble(),
                        )
                    }

                    // User unsharp mask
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
     * Edge-preserving paper illumination normalization on the LAB L-channel (CV_8UC1).
     * Downscales to ~520px long edge, bridges thin dark strokes with a small MORPH_CLOSE(7x7),
     * runs medianBlur(25) to erase text while preserving sharp shadow boundaries (no bright bleed),
     * lightly smooths with GaussianBlur(9x9), upscales with INTER_CUBIC, and divides L by bgL.
     */
    internal fun estimatePaperIlluminationOnL(lChannel: Mat, dstNormL: Mat) {
        val fullSize = lChannel.size()
        val longEdge = max(fullSize.width, fullSize.height)
        val scale = (520.0 / longEdge).coerceAtMost(1.0)
        val smallW = max(16.0, fullSize.width * scale)
        val smallH = max(16.0, fullSize.height * scale)
        val smallSize = Size(smallW, smallH)

        val closeDim = safeOddKernel(min(smallW, smallH), preferred = 7, maxVal = 9)
        val medianK = safeOddKernel(min(smallW, smallH), preferred = 25, maxVal = 31)
        val gaussK = safeOddKernel(min(smallW, smallH), preferred = 9, maxVal = 11)
        val closeKernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(closeDim.toDouble(), closeDim.toDouble()),
        )
        try {
            Mat().use { small ->
                Imgproc.resize(lChannel, small, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
                Mat().use { bridged ->
                    // Small closing fills narrow ink strokes before median surface estimation
                    Imgproc.morphologyEx(small, bridged, Imgproc.MORPH_CLOSE, closeKernel)
                    Mat().use { medianBg ->
                        Imgproc.medianBlur(bridged, medianBg, medianK)
                        Mat().use { bgSmall ->
                            Imgproc.GaussianBlur(
                                medianBg,
                                bgSmall,
                                Size(gaussK.toDouble(), gaussK.toDouble()),
                                0.0,
                            )
                            // Guard against dividing near-zero black border pixels
                            Core.max(bgSmall, Scalar(24.0), bgSmall)
                            Mat().use { bgFull ->
                                Imgproc.resize(bgSmall, bgFull, fullSize, 0.0, 0.0, Imgproc.INTER_CUBIC)
                                Core.divide(lChannel, bgFull, dstNormL, 255.0)
                            }
                        }
                    }
                }
            }
        } finally {
            closeKernel.release()
        }
    }

    /**
     * Removes local yellow bulb casts and cool shadow tints across blank paper using pure OpenCV ops.
     * Produces neutral-centered `cleanA` / `cleanB` (128 = neutral gray/white) and `chromaDelta`
     * (sum of |A - bgA| + |B - bgB|) so colored inks/stamps remain easily separable from paper.
     */
    private fun neutralizePaperChroma(
        aChannel: Mat,
        bChannel: Mat,
        cleanA: Mat,
        cleanB: Mat,
        chromaDelta: Mat,
    ) {
        val fullSize = aChannel.size()
        val longEdge = max(fullSize.width, fullSize.height)
        val scale = (260.0 / longEdge).coerceAtMost(1.0)
        val smallW = max(16.0, fullSize.width * scale)
        val smallH = max(16.0, fullSize.height * scale)
        val smallSize = Size(smallW, smallH)

        val medianK = safeOddKernel(min(smallW, smallH), preferred = 21, maxVal = 25)
        val gaussK = safeOddKernel(min(smallW, smallH), preferred = 9, maxVal = 11)

        Mat().use { bgA ->
            Mat().use { bgB ->
                estimateChromaSurface(aChannel, bgA, fullSize, smallSize, medianK, gaussK)
                estimateChromaSurface(bChannel, bgB, fullSize, smallSize, medianK, gaussK)

                // clean = clamp(channel - bg + 128, 0..255) computed cleanly in CV_16S
                subtractShift128(aChannel, bgA, cleanA)
                subtractShift128(bChannel, bgB, cleanB)

                Mat().use { diffA ->
                    Mat().use { diffB ->
                        Core.absdiff(aChannel, bgA, diffA)
                        Core.absdiff(bChannel, bgB, diffB)
                        Core.add(diffA, diffB, chromaDelta)
                    }
                }
            }
        }
    }

    private fun estimateChromaSurface(
        src: Mat,
        dstFull: Mat,
        fullSize: Size,
        smallSize: Size,
        medianK: Int,
        gaussK: Int,
    ) {
        Mat().use { small ->
            Imgproc.resize(src, small, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
            Mat().use { med ->
                Imgproc.medianBlur(small, med, medianK)
                Mat().use { smooth ->
                    Imgproc.GaussianBlur(med, smooth, Size(gaussK.toDouble(), gaussK.toDouble()), 0.0)
                    Imgproc.resize(smooth, dstFull, fullSize, 0.0, 0.0, Imgproc.INTER_CUBIC)
                }
            }
        }
    }

    private fun subtractShift128(src: Mat, bg: Mat, dst: Mat) {
        Mat().use { src16 ->
            Mat().use { bg16 ->
                Mat().use { diff16 ->
                    src.convertTo(src16, CvType.CV_16SC1)
                    bg.convertTo(bg16, CvType.CV_16SC1)
                    Core.subtract(src16, bg16, diff16)
                    Core.add(diff16, Scalar(128.0), diff16)
                    diff16.convertTo(dst, CvType.CV_8UC1)
                }
            }
        }
    }

    /**
     * Flagship flatbed-scanner preset: wipes shadows & warm casts to crisp pure #FFFFFF paper
     * using a smooth Hermite S-curve while keeping ink strokes anti-aliased and signatures/stamps vivid.
     */
    private fun applyTrueScan(rgb: Mat, dst: Mat, shadowClean: Float) {
        val cleanStrength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val ch = ArrayList<Mat>(3)
            Core.split(lab, ch)
            ch.useAll { c ->
                Mat().use { normL ->
                    Mat().use { mappedL ->
                        Mat().use { cleanA ->
                            Mat().use { cleanB ->
                                Mat().use { chromaDelta ->
                                    estimatePaperIlluminationOnL(c[0], normL)
                                    neutralizePaperChroma(c[1], c[2], cleanA, cleanB, chromaDelta)

                                    val (pLow, pPaper) = computePercentiles(normL, lowPct = 0.015, highPct = 0.80)
                                    // Higher shadowClean pulls darker residual shadow grays cleanly to L=255
                                    val whiteKnee = (pPaper - 26.0 * cleanStrength).coerceIn(145.0, 246.0)
                                    val blackKnee = (pLow * 0.85 + 10.0 * cleanStrength).coerceIn(0.0, (whiteKnee - 55.0).coerceAtLeast(25.0))
                                    applySmoothStepLut(normL, mappedL, blackKnee, whiteKnee)

                                    // Gate blank paper (bright L & low local chroma delta) to exact neutral (128, 128) => #FFFFFF
                                    val brightCut = (248.0 - 10.0 * cleanStrength).coerceIn(228.0, 250.0)
                                    val chromaCut = (10.0 + 8.0 * cleanStrength).coerceIn(8.0, 22.0)
                                    Mat().use { brightMask ->
                                        Mat().use { neutralMask ->
                                            Mat().use { paperMask ->
                                                Imgproc.threshold(mappedL, brightMask, brightCut, 255.0, Imgproc.THRESH_BINARY)
                                                Imgproc.threshold(chromaDelta, neutralMask, chromaCut, 255.0, Imgproc.THRESH_BINARY_INV)
                                                Core.bitwise_and(brightMask, neutralMask, paperMask)

                                                // Subtle +8% chroma clarity on inks/stamps/photos before locking blank paper to pure neutral
                                                boostNeutralCenteredChannel(cleanA, 1.08)
                                                boostNeutralCenteredChannel(cleanB, 1.08)
                                                cleanA.setTo(Scalar(128.0), paperMask)
                                                cleanB.setTo(Scalar(128.0), paperMask)
                                                mappedL.setTo(Scalar(255.0), paperMask)
                                            }
                                        }
                                    }

                                    Core.merge(listOf(mappedL, cleanA, cleanB), lab)
                                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                                }
                            }
                        }
                    }
                }
            }
        }
        applyUnsharp(dst, amount = 0.55, sigma = 0.95)
    }

    private fun applyMagicColor(rgb: Mat, dst: Mat, shadowClean: Float) {
        val cleanStrength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val channels = ArrayList<Mat>(3)
            Core.split(lab, channels)
            channels.useAll { ch ->
                Mat().use { normL ->
                    Mat().use { mappedL ->
                        Mat().use { cleanA ->
                            Mat().use { cleanB ->
                                Mat().use { chromaDelta ->
                                    estimatePaperIlluminationOnL(ch[0], normL)
                                    neutralizePaperChroma(ch[1], ch[2], cleanA, cleanB, chromaDelta)

                                    val (lowCut, highCut) = computePercentiles(normL, lowPct = 0.02, highPct = 0.84)
                                    val whiteKnee = (highCut - 20.0 * cleanStrength).coerceIn(150.0, 248.0)
                                    val blackKnee = lowCut.coerceIn(0.0, (whiteKnee - 50.0).coerceAtLeast(25.0))
                                    applySmoothStepLut(normL, mappedL, blackKnee, whiteKnee)

                                    // Vivid +20% boost on signatures, stamps, and highlights, while paper stays neutral white
                                    boostNeutralCenteredChannel(cleanA, 1.20)
                                    boostNeutralCenteredChannel(cleanB, 1.20)

                                    Mat().use { brightMask ->
                                        Mat().use { neutralMask ->
                                            Mat().use { paperMask ->
                                                Imgproc.threshold(mappedL, brightMask, 242.0, 255.0, Imgproc.THRESH_BINARY)
                                                Imgproc.threshold(chromaDelta, neutralMask, 14.0, 255.0, Imgproc.THRESH_BINARY_INV)
                                                Core.bitwise_and(brightMask, neutralMask, paperMask)
                                                cleanA.setTo(Scalar(128.0), paperMask)
                                                cleanB.setTo(Scalar(128.0), paperMask)
                                                mappedL.setTo(Scalar(255.0), paperMask)
                                            }
                                        }
                                    }

                                    Core.merge(listOf(mappedL, cleanA, cleanB), lab)
                                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                                }
                            }
                        }
                    }
                }
            }
        }
        applyUnsharp(dst, amount = 0.65, sigma = 1.0)
    }

    private fun applyAutoEnhance(rgb: Mat, dst: Mat, shadowClean: Float) {
        val cleanStrength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val channels = ArrayList<Mat>(3)
            Core.split(lab, channels)
            channels.useAll { ch ->
                Mat().use { normL ->
                    Mat().use { claheL ->
                        Mat().use { cleanA ->
                            Mat().use { cleanB ->
                                Mat().use { chromaDelta ->
                                    estimatePaperIlluminationOnL(ch[0], normL)
                                    neutralizePaperChroma(ch[1], ch[2], cleanA, cleanB, chromaDelta)
                                    val clahe = Imgproc.createCLAHE(1.8, Size(8.0, 8.0))
                                    clahe.apply(normL, claheL)
                                    // Gentle top-end lift so light gray paper edges read clean
                                    val whiteLift = (252.0 - 16.0 * cleanStrength).coerceIn(220.0, 252.0)
                                    applySmoothStepLut(claheL, ch[0], 0.0, whiteLift)
                                    Core.merge(listOf(ch[0], cleanA, cleanB), lab)
                                    Imgproc.cvtColor(lab, dst, Imgproc.COLOR_Lab2RGB)
                                }
                            }
                        }
                    }
                }
            }
        }
        applyUnsharp(dst, amount = 0.45, sigma = 1.0)
    }

    private fun applyCrispBw(rgb: Mat, dst: Mat) {
        Mat().use { gray ->
            Mat().use { lab ->
                Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
                val ch = ArrayList<Mat>(3)
                Core.split(lab, ch)
                ch.useAll { list ->
                    estimatePaperIlluminationOnL(list[0], gray)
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

    private fun applyGrayscalePro(rgb: Mat, dst: Mat, shadowClean: Float) {
        val cleanStrength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val ch = ArrayList<Mat>(3)
            Core.split(lab, ch)
            ch.useAll { list ->
                Mat().use { normL ->
                    Mat().use { mapped ->
                        estimatePaperIlluminationOnL(list[0], normL)
                        val (pLow, pHigh) = computePercentiles(normL, lowPct = 0.015, highPct = 0.82)
                        val whiteKnee = (pHigh - 22.0 * cleanStrength).coerceIn(145.0, 248.0)
                        val blackKnee = pLow.coerceIn(0.0, (whiteKnee - 55.0).coerceAtLeast(25.0))
                        applySmoothStepLut(normL, mapped, blackKnee, whiteKnee)
                        Imgproc.cvtColor(mapped, dst, Imgproc.COLOR_GRAY2RGB)
                    }
                }
            }
        }
        applyUnsharp(dst, amount = 0.45, sigma = 1.0)
    }

    private fun applyLighten(rgb: Mat, dst: Mat) {
        Mat().use { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            val ch = ArrayList<Mat>(3)
            Core.split(lab, ch)
            ch.useAll { list ->
                Mat().use { normL ->
                    estimatePaperIlluminationOnL(list[0], normL)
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

    /**
     * Smooth Hermite S-curve LUT mapping [blackKnee..whiteKnee] -> [0..255] with gentle
     * anti-aliased transitions so scanned text looks printed rather than aliased 1-bit B&W.
     */
    internal fun applySmoothStepLut(src: Mat, dst: Mat, blackKnee: Double, whiteKnee: Double) {
        val span = (whiteKnee - blackKnee).coerceAtLeast(20.0)
        val lut = Mat(1, 256, CvType.CV_8UC1)
        try {
            val table = ByteArray(256)
            for (i in 0..255) {
                val t = ((i - blackKnee) / span).coerceIn(0.0, 1.0)
                // Blend linear (35%) + cubic smoothstep (65%) for natural ink darkness & crisp white paper
                val smooth = t * t * (3.0 - 2.0 * t)
                val out = (0.35 * t + 0.65 * smooth) * 255.0
                table[i] = out.coerceIn(0.0, 255.0).toInt().toByte()
            }
            lut.put(0, 0, table)
            Core.LUT(src, lut, dst)
        } finally {
            lut.release()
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

    internal fun computePercentiles(gray: Mat, lowPct: Double, highPct: Double): Pair<Double, Double> {
        val hist = Mat()
        val mask = Mat()
        try {
            val histSize = MatOfInt(256)
            val ranges = MatOfFloat(0f, 256f)
            val channels = MatOfInt(0)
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

    private fun safeOddKernel(minDim: Double, preferred: Int, maxVal: Int): Int {
        val upper = min(maxVal, (minDim * 0.5).toInt()).coerceAtLeast(3)
        var k = preferred.coerceIn(3, upper)
        if (k % 2 == 0) k -= 1
        return k.coerceAtLeast(3)
    }
}
