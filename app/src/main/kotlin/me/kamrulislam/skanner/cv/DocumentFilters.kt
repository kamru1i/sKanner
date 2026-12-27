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
    AUTO_ENHANCE("Auto Scan"),
    TRUE_SCAN("Clean Color"),
    MAGIC_COLOR("Magic Color"),
    LIGHTEN("Lighten"),
    GRAYSCALE_PRO("Grayscale Pro"),
    CRISP_BW("Crisp B&W"),
    ORIGINAL("Original"),
}

data class FilterSettings(
    val filterType: FilterType = FilterType.AUTO_ENHANCE,
    val brightness: Float = 0f,    // -50f .. +50f
    val contrast: Float = 1.0f,    // 0.5f .. 2.0f
    val sharpness: Float = 28f,    // 0f .. 100f
    val shadowClean: Float = 80f,  // 0f .. 100f
) {
    /** Mid-gray (128) pivot offset matching Compose/Android ColorMatrix 1-to-1. */
    fun toneOffset(): Float = 128f * (1f - contrast) + brightness
}

/**
 * Commercial-grade ratio-preserving illumination & smart document enhancement engine.
 *
 * Key principles (eliminates photo bleaching, colored-card desaturation, and jagged halos):
 *  1. Broad Foreground-Excluded Illumination Field: Estimates the coarse ambient lighting map
 *     on V = max(R, G, B) while excluding dark foreground photos/logos/chips via a wide upper
 *     substrate envelope — so portrait faces and EMV chips are NEVER bleached.
 *  2. Ratio-Preserving Scalar RGB Gain: Multiplies R, G, and B by the SAME smooth lighting gain
 *     map pow(targetLit / illum, strength). Every pixel's R:G:B ratio stays 100% intact (mint-green
 *     ID cards stay authentic mint-green; red stamps & blue ink stay true-to-life).
 *  3. Substrate Color Auto-Detection: Measures bright-region HSV saturation to distinguish white
 *     office paper (applies gentle global white-balance + paper S-curve) from colored ID cards,
 *     certificates, and photo docs (preserves rich original substrate tones without bleaching).
 *  4. Single-Pass Noise-Gated Smart Sharpen: Only sharpens actual edges (|src - blur| >= 5),
 *     leaving smooth card textures, faces, and CMOS noise completely clean.
 */
object DocumentFilters {

    private data class SubstrateState(
        val medianSat: Double,
        val meanR: Double,
        val meanG: Double,
        val meanB: Double,
    )

    fun apply(source: Bitmap, settings: FilterSettings): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Mat().use { rgba ->
            Utils.bitmapToMat(source, rgba)
            Mat().use { rgb ->
                Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                Mat().use { filtered ->
                    when (settings.filterType) {
                        FilterType.ORIGINAL -> rgb.copyTo(filtered)
                        FilterType.AUTO_ENHANCE -> applyAutoScan(rgb, filtered, settings.shadowClean)
                        FilterType.TRUE_SCAN -> applyCleanColor(rgb, filtered, settings.shadowClean)
                        FilterType.MAGIC_COLOR -> applyMagicColor(rgb, filtered, settings.shadowClean)
                        FilterType.LIGHTEN -> applyLighten(rgb, filtered, settings.shadowClean)
                        FilterType.GRAYSCALE_PRO -> applyGrayscalePro(rgb, filtered, settings.shadowClean)
                        FilterType.CRISP_BW -> applyCrispBw(rgb, filtered, settings.shadowClean)
                    }

                    // Single-pass noise-gated smart sharpen (never triple-sharpen JPEGs)
                    val sharpStrength = (settings.sharpness / 100.0).coerceIn(0.0, 1.0)
                    if (settings.filterType != FilterType.ORIGINAL &&
                        settings.filterType != FilterType.CRISP_BW &&
                        sharpStrength > 0.05
                    ) {
                        applyNoiseGatedSharpen(filtered, amount = sharpStrength * 0.90)
                    }

                    // User brightness / contrast adjustments (mid-gray 128 pivot; matches live GPU ColorMatrix)
                    if (settings.contrast != 1.0f || settings.brightness != 0f) {
                        filtered.convertTo(
                            filtered,
                            -1,
                            settings.contrast.toDouble(),
                            settings.toneOffset().toDouble(),
                        )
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
     * Estimates a smooth, foreground-excluded ambient illumination field (`CV_8UC1`) matching
     * [vChannel]'s dimensions using a coarse ~96px grid. Dark objects (faces, hair, chips, logos)
     * fall below `0.74 * upperEnv` and are replaced by `upperEnv`, while gradual cast shadows stay
     * represented in the lighting map so they lift cleanly without bleaching foreground content.
     */
    private fun estimateSmoothIlluminationField(vChannel: Mat, dstIllumFull: Mat) {
        val fullSize = vChannel.size()
        val longEdge = max(fullSize.width, fullSize.height)
        val scale = (96.0 / longEdge).coerceAtMost(1.0)
        val smallW = max(24.0, fullSize.width * scale)
        val smallH = max(24.0, fullSize.height * scale)
        val smallSize = Size(smallW, smallH)
        val minSmall = min(smallW, smallH)

        val upperDilateK = safeOddKernel(minSmall, preferred = 29, maxRatio = 0.85, maxCap = 31)
        val upperGaussK = safeOddKernel(minSmall, preferred = 21, maxRatio = 0.75, maxCap = 23)
        val closeK = safeOddKernel(minSmall, preferred = 7, maxRatio = 0.45, maxCap = 9)
        val maskDilateK = safeOddKernel(minSmall, preferred = 5, maxRatio = 0.35, maxCap = 7)
        val finalGaussK = safeOddKernel(minSmall, preferred = 17, maxRatio = 0.65, maxCap = 19)

        val upperKernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(upperDilateK.toDouble(), upperDilateK.toDouble()),
        )
        val closeKernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(closeK.toDouble(), closeK.toDouble()),
        )
        val maskKernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(maskDilateK.toDouble(), maskDilateK.toDouble()),
        )

        try {
            Mat().use { smallV ->
                Imgproc.resize(vChannel, smallV, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
                Mat().use { upperDilated ->
                    Mat().use { upperEnv ->
                        Imgproc.dilate(smallV, upperDilated, upperKernel)
                        Imgproc.GaussianBlur(
                            upperDilated,
                            upperEnv,
                            Size(upperGaussK.toDouble(), upperGaussK.toDouble()),
                            0.0,
                        )
                        Mat().use { closedV ->
                            Imgproc.morphologyEx(smallV, closedV, Imgproc.MORPH_CLOSE, closeKernel)
                            // Exclude dark foreground objects (closedV < 0.74 * upperEnv)
                            Mat().use { threshFloat ->
                                Mat().use { upperF ->
                                    Mat().use { closedF ->
                                        Mat().use { fgMaskF ->
                                            Mat().use { fgMask ->
                                                upperEnv.convertTo(upperF, CvType.CV_32FC1)
                                                closedV.convertTo(closedF, CvType.CV_32FC1)
                                                Core.multiply(upperF, Scalar(0.74), threshFloat)
                                                Core.compare(closedF, threshFloat, fgMask, Core.CMP_LT)
                                                Imgproc.dilate(fgMask, fgMask, maskKernel)

                                                Mat().use { filled ->
                                                    closedV.copyTo(filled)
                                                    upperEnv.copyTo(filled, fgMask)
                                                    Mat().use { smooth ->
                                                        Imgproc.GaussianBlur(
                                                            filled,
                                                            smooth,
                                                            Size(finalGaussK.toDouble(), finalGaussK.toDouble()),
                                                            0.0,
                                                        )
                                                        Core.max(smooth, Scalar(38.0), smooth)
                                                        Imgproc.resize(
                                                            smooth,
                                                            dstIllumFull,
                                                            fullSize,
                                                            0.0,
                                                            0.0,
                                                            Imgproc.INTER_CUBIC,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            upperKernel.release()
            closeKernel.release()
            maskKernel.release()
        }
    }

    /**
     * Photo- and stamp-safe illumination normalization on a single channel (reused by OcrPreprocessor).
     */
    internal fun estimatePaperIlluminationOnL(lChannel: Mat, dstNormL: Mat) {
        Mat().use { illumFull ->
            estimateSmoothIlluminationField(lChannel, illumFull)
            Core.max(illumFull, Scalar(38.0), illumFull)
            Core.divide(lChannel, illumFull, dstNormL, 255.0)
        }
    }

    /**
     * Ratio-preserving RGB deshadowing: multiplies R, G, and B by the EXACT SAME smooth scalar gain
     * map pow(targetLit / illum, strength), clamped safely to [0.96, 2.15].
     */
    private fun deshadowRgbPreservingColor(rgb: Mat, dst: Mat, shadowClean: Float) {
        val strength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        if (strength <= 0.01) {
            rgb.copyTo(dst)
            return
        }

        val ch = ArrayList<Mat>(3)
        Core.split(rgb, ch)
        ch.useAll { c ->
            Mat().use { maxRG ->
                Mat().use { v ->
                    Core.max(c[0], c[1], maxRG)
                    Core.max(maxRG, c[2], v)

                    Mat().use { illumFull ->
                        estimateSmoothIlluminationField(v, illumFull)
                        val (_, p90) = computePercentiles(illumFull, lowPct = 0.05, highPct = 0.90)
                        val targetLit = p90.coerceIn(130.0, 248.0)

                        Mat().use { illumF ->
                            Mat().use { targetMat ->
                                Mat().use { gain ->
                                    Mat().use { gain3 ->
                                        Mat().use { rgbF ->
                                            Mat().use { outF ->
                                                illumFull.convertTo(illumF, CvType.CV_32FC1)
                                                Core.max(illumF, Scalar(38.0), illumF)
                                                targetMat.create(illumF.size(), CvType.CV_32FC1)
                                                targetMat.setTo(Scalar(targetLit))
                                                Core.divide(targetMat, illumF, gain)
                                                Core.max(gain, Scalar(0.96), gain)
                                                Core.min(gain, Scalar(2.15), gain)
                                                if (strength < 0.99) {
                                                    Core.pow(gain, strength, gain)
                                                }
                                                Core.max(gain, Scalar(0.96), gain)
                                                Core.min(gain, Scalar(2.15), gain)

                                                Core.merge(listOf(gain, gain, gain), gain3)
                                                rgb.convertTo(rgbF, CvType.CV_32FC3)
                                                Core.multiply(rgbF, gain3, outF)
                                                outF.convertTo(dst, CvType.CV_8UC3)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Samples bright background pixels (top 35% luminance) to detect white office paper
     * vs. colored substrates (Smart NID cards, passports, tinted certificates, photo docs).
     */
    private fun measureSubstrateState(rgb: Mat): SubstrateState {
        val longEdge = max(rgb.cols(), rgb.rows()).toDouble()
        val scale = (200.0 / longEdge).coerceAtMost(1.0)
        val sz = Size(max(24.0, rgb.cols() * scale), max(24.0, rgb.rows() * scale))
        return Mat().use { small ->
            Imgproc.resize(rgb, small, sz, 0.0, 0.0, Imgproc.INTER_AREA)
            Mat().use { hsv ->
                Imgproc.cvtColor(small, hsv, Imgproc.COLOR_RGB2HSV)
                val hsvCh = ArrayList<Mat>(3)
                Core.split(hsv, hsvCh)
                hsvCh.useAll { hc ->
                    val (_, p65V) = computePercentiles(hc[2], lowPct = 0.05, highPct = 0.65)
                    Mat().use { brightMask ->
                        Imgproc.threshold(hc[2], brightMask, p65V - 1.0, 255.0, Imgproc.THRESH_BINARY)
                        val satHist = computeMaskedMedian(hc[1], brightMask)
                        val meanScalar = Core.mean(small, brightMask)
                        SubstrateState(
                            medianSat = satHist,
                            meanR = meanScalar.`val`[0].coerceAtLeast(1.0),
                            meanG = meanScalar.`val`[1].coerceAtLeast(1.0),
                            meanB = meanScalar.`val`[2].coerceAtLeast(1.0),
                        )
                    }
                }
            }
        }
    }

    private fun applyAutoScan(rgb: Mat, dst: Mat, shadowClean: Float) {
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, shadowClean)
            val state = measureSubstrateState(deshadowed)
            if (state.medianSat > 24.0) {
                // Colored ID card / certificate / photo doc: preserve authentic colors cleanly
                applyGlobalAutoLevels(deshadowed, dst, lowPct = 0.01, highPct = 0.99, outLow = 4.0, outHigh = 250.0)
                applyHsvVibrancy(dst, 1.08)
            } else {
                // White/off-white paper: gentle global WB + natural office white lift
                val strength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
                applyGlobalWhiteBalance(deshadowed, dst, state)
                val (pLow, pPaper) = computeRgbLumaPercentiles(dst, 0.015, 0.82)
                val whiteKnee = (pPaper - 10.0 * strength).coerceIn(170.0, 250.0)
                val blackKnee = (pLow * 0.9).coerceIn(0.0, (whiteKnee - 65.0).coerceAtLeast(25.0))
                applySmoothStepLutRgb(dst, dst, blackKnee, whiteKnee)
                applyHsvVibrancy(dst, 1.06)
            }
        }
    }

    private fun applyCleanColor(rgb: Mat, dst: Mat, shadowClean: Float) {
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, shadowClean)
            applyGlobalAutoLevels(deshadowed, dst, lowPct = 0.01, highPct = 0.99, outLow = 4.0, outHigh = 250.0)
        }
    }

    private fun applyMagicColor(rgb: Mat, dst: Mat, shadowClean: Float) {
        val strength = (shadowClean / 100.0).coerceIn(0.0, 1.0)
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, shadowClean)
            val state = measureSubstrateState(deshadowed)
            if (state.medianSat <= 26.0) {
                // White office paper: global WB + crisp smooth white paper lift + vivid inks
                applyGlobalWhiteBalance(deshadowed, dst, state)
                val (pLow, pPaper) = computeRgbLumaPercentiles(dst, 0.015, 0.76)
                val whiteKnee = (pPaper - 14.0 * strength).coerceIn(160.0, 246.0)
                val blackKnee = pLow.coerceIn(0.0, (whiteKnee - 60.0).coerceAtLeast(25.0))
                applySmoothStepLutRgb(dst, dst, blackKnee, whiteKnee)
                applyHsvVibrancy(dst, 1.18)
            } else {
                // Colored ID card / certificate / photo doc: NEVER bleach substrate!
                val (pLow, pHigh) = computeRgbLumaPercentiles(deshadowed, 0.015, 0.98)
                val whiteKnee = (pHigh + 4.0).coerceIn(185.0, 252.0)
                val blackKnee = (pLow * 0.85).coerceIn(0.0, (whiteKnee - 65.0).coerceAtLeast(25.0))
                applySmoothStepLutRgb(deshadowed, dst, blackKnee, whiteKnee)
                applyHsvVibrancy(dst, 1.14)
            }
        }
    }

    private fun applyLighten(rgb: Mat, dst: Mat, shadowClean: Float) {
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, (shadowClean * 0.85f).coerceIn(0f, 100f))
            val lut = Mat(1, 256, CvType.CV_8UC1)
            try {
                val table = ByteArray(256)
                for (i in 0..255) {
                    val lifted = ((i / 255.0).pow(0.76) * 255.0).coerceIn(0.0, 255.0)
                    table[i] = lifted.toInt().toByte()
                }
                lut.put(0, 0, table)
                Core.LUT(deshadowed, lut, dst)
            } finally {
                lut.release()
            }
        }
    }

    private fun applyGrayscalePro(rgb: Mat, dst: Mat, shadowClean: Float) {
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, shadowClean)
            Mat().use { gray ->
                Imgproc.cvtColor(deshadowed, gray, Imgproc.COLOR_RGB2GRAY)
                val (pLow, pHigh) = computePercentiles(gray, lowPct = 0.015, highPct = 0.96)
                val whiteKnee = pHigh.coerceIn(160.0, 250.0)
                val blackKnee = pLow.coerceIn(0.0, (whiteKnee - 55.0).coerceAtLeast(25.0))
                Mat().use { stretched ->
                    applySmoothStepLut(gray, stretched, blackKnee, whiteKnee)
                    Imgproc.cvtColor(stretched, dst, Imgproc.COLOR_GRAY2RGB)
                }
            }
        }
    }

    private fun applyCrispBw(rgb: Mat, dst: Mat, shadowClean: Float) {
        Mat().use { deshadowed ->
            deshadowRgbPreservingColor(rgb, deshadowed, shadowClean)
            Mat().use { gray ->
                Imgproc.cvtColor(deshadowed, gray, Imgproc.COLOR_RGB2GRAY)
                Mat().use { denoised ->
                    Imgproc.medianBlur(gray, denoised, 3)
                    Mat().use { bw ->
                        val blockSize = (max(gray.cols(), gray.rows()) / 65).let {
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
    }

    private fun applyGlobalWhiteBalance(src: Mat, dst: Mat, state: SubstrateState) {
        val target = (state.meanR + state.meanG + state.meanB) / 3.0
        val gR = (target / state.meanR).coerceIn(0.88, 1.16)
        val gG = (target / state.meanG).coerceIn(0.88, 1.16)
        val gB = (target / state.meanB).coerceIn(0.88, 1.16)

        val ch = ArrayList<Mat>(3)
        Core.split(src, ch)
        ch.useAll { c ->
            c[0].convertTo(c[0], CvType.CV_8UC1, gR, 0.0)
            c[1].convertTo(c[1], CvType.CV_8UC1, gG, 0.0)
            c[2].convertTo(c[2], CvType.CV_8UC1, gB, 0.0)
            Core.merge(c, dst)
        }
    }

    private fun applyGlobalAutoLevels(
        src: Mat,
        dst: Mat,
        lowPct: Double,
        highPct: Double,
        outLow: Double,
        outHigh: Double,
    ) {
        val (pLow, pHigh) = computeRgbLumaPercentiles(src, lowPct, highPct)
        val span = (pHigh - pLow).coerceAtLeast(30.0)
        val outSpan = outHigh - outLow
        val lut = Mat(1, 256, CvType.CV_8UC1)
        try {
            val table = ByteArray(256)
            for (i in 0..255) {
                val t = ((i - pLow) / span).coerceIn(0.0, 1.0)
                table[i] = (outLow + t * outSpan).coerceIn(0.0, 255.0).toInt().toByte()
            }
            lut.put(0, 0, table)
            Core.LUT(src, lut, dst)
        } finally {
            lut.release()
        }
    }

    private fun applyHsvVibrancy(rgbDst: Mat, satFactor: Double) {
        Mat().use { hsv ->
            Imgproc.cvtColor(rgbDst, hsv, Imgproc.COLOR_RGB2HSV)
            val ch = ArrayList<Mat>(3)
            Core.split(hsv, ch)
            ch.useAll { c ->
                c[1].convertTo(c[1], CvType.CV_8UC1, satFactor, 0.0)
                Core.merge(c, hsv)
                Imgproc.cvtColor(hsv, rgbDst, Imgproc.COLOR_HSV2RGB)
            }
        }
    }

    /**
     * Single-pass noise-gated unsharp masking: leaves flat paper/skin/noise (|src - blur| < 5)
     * untouched while crisping genuine text strokes and fine borders without crunchy white halos.
     */
    private fun applyNoiseGatedSharpen(srcDst: Mat, amount: Double) {
        Mat().use { blur ->
            Imgproc.GaussianBlur(srcDst, blur, Size(0.0, 0.0), 0.95)
            Mat().use { diff ->
                Core.absdiff(srcDst, blur, diff)
                Mat().use { diffGray ->
                    Imgproc.cvtColor(diff, diffGray, Imgproc.COLOR_RGB2GRAY)
                    Mat().use { edgeMask ->
                        Imgproc.threshold(diffGray, edgeMask, 5.0, 255.0, Imgproc.THRESH_BINARY)
                        Imgproc.GaussianBlur(edgeMask, edgeMask, Size(3.0, 3.0), 0.0)
                        Mat().use { sharpened ->
                            Core.addWeighted(srcDst, 1.0 + amount, blur, -amount, 0.0, sharpened)
                            Mat().use { maskF ->
                                Mat().use { mask3F ->
                                    Mat().use { srcF ->
                                        Mat().use { sharpF ->
                                            edgeMask.convertTo(maskF, CvType.CV_32FC1, 1.0 / 255.0)
                                            Core.merge(listOf(maskF, maskF, maskF), mask3F)
                                            srcDst.convertTo(srcF, CvType.CV_32FC3)
                                            sharpened.convertTo(sharpF, CvType.CV_32FC3)
                                            Core.subtract(sharpF, srcF, sharpF)
                                            Core.multiply(sharpF, mask3F, sharpF)
                                            Core.add(srcF, sharpF, srcF)
                                            srcF.convertTo(srcDst, CvType.CV_8UC3)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Smooth Hermite S-curve LUT applied identically to all 3 RGB channels (preserves hue).
     */
    private fun applySmoothStepLutRgb(src: Mat, dst: Mat, blackKnee: Double, whiteKnee: Double) {
        val span = (whiteKnee - blackKnee).coerceAtLeast(20.0)
        val lut = Mat(1, 256, CvType.CV_8UC1)
        try {
            val table = ByteArray(256)
            for (i in 0..255) {
                val t = ((i - blackKnee) / span).coerceIn(0.0, 1.0)
                val smooth = t * t * (3.0 - 2.0 * t)
                val out = (0.40 * t + 0.60 * smooth) * 255.0
                table[i] = out.coerceIn(0.0, 255.0).toInt().toByte()
            }
            lut.put(0, 0, table)
            Core.LUT(src, lut, dst)
        } finally {
            lut.release()
        }
    }

    /**
     * Smooth Hermite S-curve LUT on a single-channel Mat (reused by OcrPreprocessor).
     */
    internal fun applySmoothStepLut(src: Mat, dst: Mat, blackKnee: Double, whiteKnee: Double) {
        val span = (whiteKnee - blackKnee).coerceAtLeast(20.0)
        val lut = Mat(1, 256, CvType.CV_8UC1)
        try {
            val table = ByteArray(256)
            for (i in 0..255) {
                val t = ((i - blackKnee) / span).coerceIn(0.0, 1.0)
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

    private fun computeRgbLumaPercentiles(rgb: Mat, lowPct: Double, highPct: Double): Pair<Double, Double> =
        Mat().use { gray ->
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            computePercentiles(gray, lowPct, highPct)
        }

    private fun computeMaskedMedian(channel: Mat, mask: Mat): Double {
        val hist = Mat()
        try {
            val histSize = MatOfInt(256)
            val ranges = MatOfFloat(0f, 256f)
            val channels = MatOfInt(0)
            try {
                Imgproc.calcHist(listOf(channel), channels, mask, hist, histSize, ranges)
            } finally {
                histSize.release()
                ranges.release()
                channels.release()
            }
            val total = Core.countNonZero(mask).toDouble().coerceAtLeast(1.0)
            val half = total * 0.5
            var cum = 0.0
            for (i in 0..255) {
                cum += hist.get(i, 0)[0]
                if (cum >= half) return i.toDouble()
            }
            return 0.0
        } finally {
            hist.release()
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

    private fun safeOddKernel(minDim: Double, preferred: Int, maxRatio: Double, maxCap: Int): Int {
        val upper = min(maxCap, (minDim * maxRatio).toInt()).coerceAtLeast(3)
        var k = preferred.coerceIn(3, upper)
        if (k % 2 == 0) k -= 1
        return k.coerceAtLeast(3)
    }
}
