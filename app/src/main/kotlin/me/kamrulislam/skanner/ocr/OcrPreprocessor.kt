package me.kamrulislam.skanner.ocr

import android.graphics.Bitmap
import me.kamrulislam.skanner.cv.DocumentFilters
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.cv.use
import me.kamrulislam.skanner.cv.useAll
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Prepares a clean, shadow-stripped, high-contrast grayscale/RGB bitmap optimized for
 * maximum Bangla + English accuracy across Tesseract 5.5, ML Kit, and Gemini Vision.
 */
object OcrPreprocessor {

    private const val OCR_MAX_LONG_EDGE = 2200

    fun prepareForOcr(source: Bitmap): Bitmap {
        val scaled = ExifBitmapLoader.downscaleForPreview(source, OCR_MAX_LONG_EDGE)
        val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        try {
            Mat().use { rgba ->
                Utils.bitmapToMat(scaled, rgba)
                Mat().use { rgb ->
                    Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                    Mat().use { lab ->
                        Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
                        val ch = ArrayList<Mat>(3)
                        Core.split(lab, ch)
                        ch.useAll { c ->
                            Mat().use { normL ->
                                Mat().use { stretched ->
                                    DocumentFilters.estimatePaperIlluminationOnL(c[0], normL)
                                    val (lowCut, highCut) = DocumentFilters.computePercentiles(normL, 0.02, 0.85)
                                    val whiteKnee = (highCut - 14.0).coerceIn(155.0, 245.0)
                                    val blackKnee = lowCut.coerceIn(0.0, (whiteKnee - 55.0).coerceAtLeast(25.0))
                                    DocumentFilters.applySmoothStepLut(normL, stretched, blackKnee, whiteKnee)

                                    Mat().use { blur ->
                                        Imgproc.GaussianBlur(stretched, blur, Size(0.0, 0.0), 0.9)
                                        Core.addWeighted(stretched, 1.45, blur, -0.45, 0.0, stretched)
                                    }
                                    Mat().use { outRgba ->
                                        Imgproc.cvtColor(stretched, outRgba, Imgproc.COLOR_GRAY2RGBA)
                                        Utils.matToBitmap(outRgba, out)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return out
        } catch (_: Throwable) {
            out.recycle()
            return scaled.copy(Bitmap.Config.ARGB_8888, false)
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }
}
