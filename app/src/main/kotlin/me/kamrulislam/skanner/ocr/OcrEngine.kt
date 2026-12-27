package me.kamrulislam.skanner.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Normalized bounding box of an OCR text line in [0f..1f] relative to the rendered page image.
 */
data class OcrLineBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun toJsonLine(): String {
        val escaped = text
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
            .replace("\r", " ")
        return """{"t":"$escaped","l":$left,"tp":$top,"r":$right,"b":$bottom}"""
    }

    companion object {
        private val BOX_REGEX = Regex(
            """"t"\s*:\s*"((?:\\.|[^"\\])*)"\s*,\s*"l"\s*:\s*([0-9.eE+-]+)\s*,\s*"tp"\s*:\s*([0-9.eE+-]+)\s*,\s*"r"\s*:\s*([0-9.eE+-]+)\s*,\s*"b"\s*:\s*([0-9.eE+-]+)""",
        )

        fun listToJson(boxes: List<OcrLineBox>): String =
            "[${boxes.joinToString(",") { it.toJsonLine() }}]"

        fun listFromJson(json: String?): List<OcrLineBox> {
            if (json.isNullOrBlank()) return emptyList()
            return BOX_REGEX.findAll(json).mapNotNull { m ->
                val raw = m.groupValues[1]
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                val l = m.groupValues[2].toFloatOrNull() ?: return@mapNotNull null
                val tp = m.groupValues[3].toFloatOrNull() ?: return@mapNotNull null
                val r = m.groupValues[4].toFloatOrNull() ?: return@mapNotNull null
                val b = m.groupValues[5].toFloatOrNull() ?: return@mapNotNull null
                if (raw.isBlank()) null else OcrLineBox(raw, l, tp, r, b)
            }.toList()
        }
    }
}

data class OcrResult(
    val fullText: String,
    val lines: List<OcrLineBox>,
)

/**
 * Pure-Kotlin helper that proposes a clean document title from OCR output.
 */
object SmartTitleHelper {
    fun suggestTitle(ocrText: String, timestampMs: Long = System.currentTimeMillis()): String {
        val candidate = ocrText
            .lineSequence()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .firstOrNull { line ->
                line.length in 4..48 && line.any { it.isLetter() } && !line.all { it.isDigit() }
            }
        if (candidate != null) {
            return candidate
                .replace(Regex("""[\\/:*?"<>|]+"""), " ")
                .trim()
                .take(40)
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US)
        return "sKanner_${sdf.format(Date(timestampMs))}"
    }
}

/**
 * 100% offline on-device OCR powered by Google ML Kit Text Recognition.
 */
object OcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognize(bitmap: Bitmap): OcrResult = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)

        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val boxes = ArrayList<OcrLineBox>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val rect = line.boundingBox ?: continue
                        val txt = line.text.trim()
                        if (txt.isEmpty()) continue
                        boxes.add(
                            OcrLineBox(
                                text = txt,
                                left = (rect.left / w).coerceIn(0f, 1f),
                                top = (rect.top / h).coerceIn(0f, 1f),
                                right = (rect.right / w).coerceIn(0f, 1f),
                                bottom = (rect.bottom / h).coerceIn(0f, 1f),
                            ),
                        )
                    }
                }
                if (cont.isActive) {
                    cont.resume(OcrResult(fullText = visionText.text.trim(), lines = boxes))
                }
            }
            .addOnFailureListener { err ->
                if (cont.isActive) cont.resumeWithException(err)
            }
    }
}
