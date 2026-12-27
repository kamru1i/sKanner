package me.kamrulislam.skanner.cv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.opencv.core.Mat
import java.io.File
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Releases native OpenCV Mat memory deterministically even when exceptions occur.
 */
inline fun <M : Mat, T> M.use(block: (M) -> T): T {
    try {
        return block(this)
    } finally {
        release()
    }
}

/**
 * Releases every Mat inside a list after [block] completes.
 */
inline fun <T> List<Mat>.useAll(block: (List<Mat>) -> T): T {
    try {
        return block(this)
    } finally {
        forEach { it.release() }
    }
}

/**
 * Pure-Kotlin 2D normalized point in [0f, 1f] coordinate space (JVM-unit-testable).
 */
data class NormPoint(val x: Float, val y: Float) {
    fun clamped(): NormPoint = NormPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

/**
 * Four document corners ordered deterministically: [topLeft, topRight, bottomRight, bottomLeft].
 * All coordinates are normalized in [0f..1f] relative to the upright image width/height.
 */
data class NormalizedQuad(
    val topLeft: NormPoint,
    val topRight: NormPoint,
    val bottomRight: NormPoint,
    val bottomLeft: NormPoint,
) {
    fun asList(): List<NormPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun clamped(): NormalizedQuad = NormalizedQuad(
        topLeft = topLeft.clamped(),
        topRight = topRight.clamped(),
        bottomRight = bottomRight.clamped(),
        bottomLeft = bottomLeft.clamped(),
    )

    fun areaFraction(): Float {
        val pts = asList()
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.x * b.y - b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    fun isConvex(): Boolean {
        val pts = asList()
        var sign = 0
        for (i in pts.indices) {
            val p0 = pts[i]
            val p1 = pts[(i + 1) % 4]
            val p2 = pts[(i + 2) % 4]
            val cross = (p1.x - p0.x) * (p2.y - p1.y) - (p1.y - p0.y) * (p2.x - p1.x)
            if (abs(cross) > 1e-6f) {
                val s = if (cross > 0f) 1 else -1
                if (sign == 0) sign = s else if (sign != s) return false
            }
        }
        return sign != 0
    }

    fun rotate90Clockwise(): NormalizedQuad {
        fun rot(p: NormPoint) = NormPoint(1f - p.y, p.x)
        return orderPoints(listOf(rot(topLeft), rot(topRight), rot(bottomRight), rot(bottomLeft)))
    }

    fun rotate90CounterClockwise(): NormalizedQuad {
        fun rot(p: NormPoint) = NormPoint(p.y, 1f - p.x)
        return orderPoints(listOf(rot(topLeft), rot(topRight), rot(bottomRight), rot(bottomLeft)))
    }

    /**
     * Pure Kotlin JSON serialization so JVM unit tests never depend on stubbed org.json.
     */
    fun toJson(): String {
        fun fmt(p: NormPoint) = """{"x":${p.x},"y":${p.y}}"""
        return "[${fmt(topLeft)},${fmt(topRight)},${fmt(bottomRight)},${fmt(bottomLeft)}]"
    }

    companion object {
        val FULL: NormalizedQuad = NormalizedQuad(
            topLeft = NormPoint(0f, 0f),
            topRight = NormPoint(1f, 0f),
            bottomRight = NormPoint(1f, 1f),
            bottomLeft = NormPoint(0f, 1f),
        )

        val DEFAULT_INSET: NormalizedQuad = NormalizedQuad(
            topLeft = NormPoint(0.08f, 0.08f),
            topRight = NormPoint(0.92f, 0.08f),
            bottomRight = NormPoint(0.92f, 0.92f),
            bottomLeft = NormPoint(0.08f, 0.92f),
        )

        private val NUMBER_PAIR_REGEX =
            Regex(""""x"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)\s*,\s*"y"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")

        fun fromJson(json: String?): NormalizedQuad {
            if (json.isNullOrBlank()) return DEFAULT_INSET
            val matches = NUMBER_PAIR_REGEX.findAll(json).toList()
            if (matches.size < 4) return DEFAULT_INSET
            val pts = matches.take(4).mapNotNull { m ->
                val x = m.groupValues[1].toFloatOrNull()
                val y = m.groupValues[2].toFloatOrNull()
                if (x != null && y != null) NormPoint(x, y).clamped() else null
            }
            if (pts.size != 4) return DEFAULT_INSET
            val ordered = orderPoints(pts)
            return if (ordered.areaFraction() >= 0.01f) ordered else DEFAULT_INSET
        }

        /**
         * Orders four arbitrary points into [TL, TR, BR, BL] using sum & diff heuristics
         * with centroid angle tie-breaking for steep perspective quads.
         */
        fun orderPoints(points: List<NormPoint>): NormalizedQuad {
            require(points.size == 4) { "Expected 4 points, got ${points.size}" }
            val bySum = points.sortedBy { it.x + it.y }
            val tl = bySum.first()
            val br = bySum.last()
            val remaining = points.filter { it !== tl && it !== br }
            // Handle edge case where two points share identical reference/values
            val mid = if (remaining.size == 2) {
                remaining
            } else {
                bySum.subList(1, 3)
            }
            val byDiff = mid.sortedBy { it.y - it.x }
            val tr = byDiff.first()
            val bl = byDiff.last()
            return NormalizedQuad(tl, tr, br, bl)
        }
    }
}

/**
 * Decodes JPEG/PNG files and content URIs into upright ARGB_8888 Bitmaps,
 * applying ExifInterface orientation and capping the long edge to protect heap memory.
 */
object ExifBitmapLoader {

    fun loadUprightBitmap(file: File, maxLongEdge: Int = 3200): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val sampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxLongEdge)

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: error("Unable to decode bitmap from ${file.absolutePath}")

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyOrientationAndCap(decoded, orientation, maxLongEdge)
    }

    fun loadUprightBitmap(context: Context, uri: Uri, maxLongEdge: Int = 3200): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uri).use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val sampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxLongEdge)

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openStream(context, uri).use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: error("Unable to decode bitmap from $uri")

        val orientation = runCatching {
            openStream(context, uri).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyOrientationAndCap(decoded, orientation, maxLongEdge)
    }

    private fun openStream(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri)
            ?: error("Unable to open stream for $uri")

    private fun computeInSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        var longSide = max(width, height)
        while (longSide / 2 >= maxLongEdge) {
            longSide /= 2
            sample *= 2
        }
        return sample
    }

    private fun applyOrientationAndCap(
        source: Bitmap,
        orientation: Int,
        maxLongEdge: Int,
    ): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }

        val rotated = if (!matrix.isIdentity) {
            val out = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (out !== source) source.recycle()
            out
        } else {
            source
        }

        val longEdge = max(rotated.width, rotated.height)
        if (longEdge <= maxLongEdge) return rotated

        val scale = maxLongEdge.toFloat() / longEdge.toFloat()
        val dstW = max(1, (rotated.width * scale).roundToInt())
        val dstH = max(1, (rotated.height * scale).roundToInt())
        val scaled = Bitmap.createScaledBitmap(rotated, dstW, dstH, true)
        if (scaled !== rotated) rotated.recycle()
        return scaled
    }

    fun rotateBitmap90(source: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(90f) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }

    fun rotateBitmap270(source: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(-90f) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }

    fun downscaleForPreview(source: Bitmap, maxLongEdge: Int): Bitmap {
        val longEdge = max(source.width, source.height)
        if (longEdge <= maxLongEdge) return source.copy(Bitmap.Config.ARGB_8888, false)
        val scale = maxLongEdge.toFloat() / longEdge.toFloat()
        val w = max(1, min(maxLongEdge, (source.width * scale).roundToInt()))
        val h = max(1, min(maxLongEdge, (source.height * scale).roundToInt()))
        return Bitmap.createScaledBitmap(source, w, h, true)
    }
}
