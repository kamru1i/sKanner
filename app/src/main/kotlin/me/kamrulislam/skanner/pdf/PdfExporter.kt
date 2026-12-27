package me.kamrulislam.skanner.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import me.kamrulislam.skanner.data.db.PageEntity
import me.kamrulislam.skanner.ocr.OcrLineBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PdfPageSize(val label: String) {
    A4("A4"),
    LETTER("Letter"),
    FIT_IMAGE("Fit Image"),
    ID_CARD_A4_2IN1("ID Card 2-in-1"),
}

enum class PdfMargin(val label: String, val points: Float) {
    NONE("None", 0f),
    SMALL("Small", 18f),
}

enum class PdfQualityPreset(
    val label: String,
    val dpiLabel: String,
    val jpegQuality: Int,
    val maxLongEdgePx: Int,
) {
    HD_PRINT("HD (Print)", "~300 DPI", 92, 2400),
    BALANCED("Balanced", "~200 DPI", 82, 1800),
    COMPACT("Compact", "~150 DPI", 68, 1280),
}

data class ExportOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val margin: PdfMargin = PdfMargin.NONE,
    val quality: PdfQualityPreset = PdfQualityPreset.BALANCED,
    val searchableOcr: Boolean = true,
)

/**
 * Watermark-free native Android PdfDocument generator with:
 *  - A4, Letter, Fit-to-Image, and ID Card 2-in-1 on A4 layouts
 *  - Selectable/Searchable invisible OCR text layer (drawn BEFORE the opaque scan bitmap
 *    so Android's Skia PDF backend preserves every glyph instead of culling alpha=0 text)
 *  - Accurate pre-export file size estimator
 */
object PdfExporter {

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842
    private const val LETTER_WIDTH_PT = 612
    private const val LETTER_HEIGHT_PT = 792

    fun estimateFileSizeBytes(pages: List<PageEntity>, options: ExportOptions): Long {
        if (pages.isEmpty()) return 0L
        var total = 4096L // PDF header/xref overhead
        val factor = when (options.quality) {
            PdfQualityPreset.HD_PRINT -> 0.90
            PdfQualityPreset.BALANCED -> 0.50
            PdfQualityPreset.COMPACT -> 0.27
        }
        for (page in pages) {
            val f = File(page.renderedPath)
            val base = if (f.exists()) f.length() else 280_000L
            total += (base * factor).toLong().coerceAtLeast(32_000L)
            if (options.searchableOcr && page.ocrText.isNotBlank()) {
                total += page.ocrText.length * 4L
            }
        }
        return total
    }

    fun exportPdf(
        outputFile: File,
        pages: List<PageEntity>,
        options: ExportOptions,
    ): File {
        require(pages.isNotEmpty()) { "Cannot export a PDF with zero pages." }
        outputFile.parentFile?.mkdirs()

        val document = PdfDocument()
        try {
            if (options.pageSize == PdfPageSize.ID_CARD_A4_2IN1) {
                renderIdCardPages(document, pages, options)
            } else {
                pages.forEachIndexed { index, page ->
                    renderSinglePage(document, index + 1, page, options)
                }
            }

            FileOutputStream(outputFile).use { out ->
                document.writeTo(out)
                out.flush()
            }
            return outputFile
        } finally {
            document.close()
        }
    }

    private fun renderSinglePage(
        document: PdfDocument,
        pageNumber: Int,
        page: PageEntity,
        options: ExportOptions,
    ) {
        val bitmap = loadRecompressedBitmap(page.renderedPath, options.quality) ?: return
        try {
            val (pageW, pageH) = when (options.pageSize) {
                PdfPageSize.A4 -> A4_WIDTH_PT to A4_HEIGHT_PT
                PdfPageSize.LETTER -> LETTER_WIDTH_PT to LETTER_HEIGHT_PT
                PdfPageSize.FIT_IMAGE, PdfPageSize.ID_CARD_A4_2IN1 -> {
                    val longEdgePt = 842f
                    val scale = longEdgePt / max(bitmap.width, bitmap.height).toFloat()
                    max(72, (bitmap.width * scale).roundToInt()) to max(72, (bitmap.height * scale).roundToInt())
                }
            }

            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create()
            val pdfPage = document.startPage(pageInfo)
            val canvas = pdfPage.canvas
            canvas.drawColor(Color.WHITE)

            val pad = options.margin.points
            val avail = RectF(pad, pad, pageW - pad, pageH - pad)
            val dst = fitInsideRect(bitmap.width.toFloat(), bitmap.height.toFloat(), avail)

            // Draw searchable OCR text FIRST in solid opaque paint, then paint the opaque bitmap OVER it.
            // Skia strips alpha=0 text nodes during PDF export, so underlaying preserves searchability cleanly.
            if (options.searchableOcr && page.ocrBlocksJson.isNotBlank()) {
                drawOcrLayerUnderBitmap(canvas, page.ocrBlocksJson, dst)
            }

            canvas.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            document.finishPage(pdfPage)
        } finally {
            bitmap.recycle()
        }
    }

    private fun renderIdCardPages(
        document: PdfDocument,
        pages: List<PageEntity>,
        options: ExportOptions,
    ) {
        val pairs = pages.chunked(2)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
        }
        pairs.forEachIndexed { idx, pair ->
            val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, idx + 1).create()
            val pdfPage = document.startPage(pageInfo)
            val canvas = pdfPage.canvas
            canvas.drawColor(Color.WHITE)

            // Crisp physical ID card proportions centered vertically on A4 (~320 x 202 pt)
            val cardMaxW = A4_WIDTH_PT * 0.62f
            val cardMaxH = A4_HEIGHT_PT * 0.28f
            val gap = 46f
            val topSlotY = if (pair.size == 1) (A4_HEIGHT_PT - cardMaxH) * 0.5f else (A4_HEIGHT_PT - (cardMaxH * 2f + gap)) * 0.5f

            pair.forEachIndexed { slot, page ->
                val bmp = loadRecompressedBitmap(page.renderedPath, options.quality) ?: return@forEachIndexed
                try {
                    val slotTop = topSlotY + slot * (cardMaxH + gap)
                    val slotRect = RectF(
                        (A4_WIDTH_PT - cardMaxW) * 0.5f,
                        slotTop,
                        (A4_WIDTH_PT + cardMaxW) * 0.5f,
                        slotTop + cardMaxH,
                    )
                    val dst = fitInsideRect(bmp.width.toFloat(), bmp.height.toFloat(), slotRect)
                    if (options.searchableOcr && page.ocrBlocksJson.isNotBlank()) {
                        drawOcrLayerUnderBitmap(canvas, page.ocrBlocksJson, dst)
                    }
                    canvas.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                    canvas.drawRect(dst, borderPaint)
                } finally {
                    bmp.recycle()
                }
            }
            document.finishPage(pdfPage)
        }
    }

    private fun drawOcrLayerUnderBitmap(canvas: Canvas, ocrBlocksJson: String, imageRect: RectF) {
        val boxes = OcrLineBox.listFromJson(ocrBlocksJson)
        if (boxes.isEmpty()) return
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        for (box in boxes) {
            val lineLeft = imageRect.left + box.left * imageRect.width()
            val lineTop = imageRect.top + box.top * imageRect.height()
            val lineRight = imageRect.left + box.right * imageRect.width()
            val lineBottom = imageRect.top + box.bottom * imageRect.height()
            val boxH = (lineBottom - lineTop).coerceAtLeast(4f)
            val boxW = (lineRight - lineLeft).coerceAtLeast(4f)

            textPaint.textSize = (boxH * 0.85f).coerceIn(4f, 72f)
            val measuredW = textPaint.measureText(box.text).coerceAtLeast(1f)
            val scaleX = (boxW / measuredW).coerceIn(0.4f, 2.5f)
            textPaint.textScaleX = scaleX
            val baseline = lineBottom - boxH * 0.15f
            canvas.drawText(box.text, lineLeft, baseline, textPaint)
        }
    }

    private fun fitInsideRect(srcW: Float, srcH: Float, bounds: RectF): RectF {
        val scale = min(bounds.width() / srcW.coerceAtLeast(1f), bounds.height() / srcH.coerceAtLeast(1f))
        val w = srcW * scale
        val h = srcH * scale
        val left = bounds.left + (bounds.width() - w) * 0.5f
        val top = bounds.top + (bounds.height() - h) * 0.5f
        return RectF(left, top, left + w, top + h)
    }

    private fun loadRecompressedBitmap(path: String, preset: PdfQualityPreset): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        var longSide = max(bounds.outWidth, bounds.outHeight)
        while (longSide / 2 >= preset.maxLongEdgePx) {
            longSide /= 2
            sample *= 2
        }

        val raw = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null

        val currentLong = max(raw.width, raw.height)
        val scaled = if (currentLong > preset.maxLongEdgePx) {
            val s = preset.maxLongEdgePx.toFloat() / currentLong.toFloat()
            val out = Bitmap.createScaledBitmap(
                raw,
                max(1, (raw.width * s).roundToInt()),
                max(1, (raw.height * s).roundToInt()),
                true,
            )
            if (out !== raw) raw.recycle()
            out
        } else {
            raw
        }

        // Round-trip through JPEG compression so the embedded PDF stream respects preset size targets
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, preset.jpegQuality, baos)
        val bytes = baos.toByteArray()
        val finalBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (finalBmp != null && finalBmp !== scaled) {
            scaled.recycle()
            return finalBmp
        }
        return scaled
    }
}
