package me.kamrulislam.skanner.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class OcrMode(val label: String, val subtitle: String) {
    OFFLINE_BANGLA_ENGLISH(
        label = "বাংলা + EN (Offline)",
        subtitle = "Tesseract 5.5 OpenMP · 100% Offline",
    ),
    OFFLINE_FAST_LATIN(
        label = "Fast EN (Offline)",
        subtitle = "ML Kit v2 · Ultra-fast English/Latin",
    ),
    AI_GEMINI_VISION(
        label = "✨ AI Ultra",
        subtitle = "Gemini 2.5 Flash · Handwriting & Tables",
    ),
}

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
    val engineUsed: OcrMode,
)

/**
 * Pure-Kotlin helper that proposes a clean document title from Bangla or English OCR output.
 */
object SmartTitleHelper {
    fun suggestTitle(ocrText: String, timestampMs: Long = System.currentTimeMillis()): String {
        val candidate = ocrText
            .lineSequence()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .firstOrNull { line ->
                val hasLetter = line.any { ch ->
                    ch.isLetter() || Character.getType(ch) == Character.NON_SPACING_MARK.toInt()
                }
                line.length in 3..48 && hasLetter && !line.all { it.isDigit() }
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
 * Triple-Engine OCR Pipeline:
 *  1. OFFLINE_BANGLA_ENGLISH: Tesseract 5.5.1 OpenMP (`ben+eng`) bundled in assets
 *  2. OFFLINE_FAST_LATIN: Google ML Kit Text Recognition v2 with reading-order sorting
 *  3. AI_GEMINI_VISION: Optional free-tier Gemini 2.5 Flash Vision API for handwriting & tables
 *
 * Every engine receives a shadow-stripped, contrast-stretched bitmap from [OcrPreprocessor].
 */
object OcrEngine {

    private val tessMutex = Mutex()

    private val mlkitRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognize(
        context: Context,
        bitmap: Bitmap,
        mode: OcrMode = OcrMode.OFFLINE_BANGLA_ENGLISH,
        geminiApiKey: String = "",
    ): OcrResult = withContext(Dispatchers.Default) {
        val cleanBmp = OcrPreprocessor.prepareForOcr(bitmap)
        try {
            when (mode) {
                OcrMode.OFFLINE_BANGLA_ENGLISH -> runTesseractBanglaEnglish(context, cleanBmp)
                OcrMode.OFFLINE_FAST_LATIN -> runMlKitLatin(cleanBmp)
                OcrMode.AI_GEMINI_VISION -> {
                    val aiText = GeminiVisionOcrClient.transcribe(cleanBmp, geminiApiKey).getOrThrow()
                    // Best-effort offline line boxes so Searchable PDF overlay still gets coordinates
                    val boxes = runCatching { runMlKitLatin(cleanBmp).lines }.getOrDefault(emptyList())
                    OcrResult(fullText = aiText, lines = boxes, engineUsed = OcrMode.AI_GEMINI_VISION)
                }
            }
        } finally {
            cleanBmp.recycle()
        }
    }

    private suspend fun runTesseractBanglaEnglish(context: Context, cleanBmp: Bitmap): OcrResult =
        tessMutex.withLock {
            val dataPath = TessDataManager.ensureModelsReady(context)
            val tess = TessBaseAPI()
            try {
                val ok = tess.init(dataPath, "ben+eng", TessBaseAPI.OEM_LSTM_ONLY)
                if (!ok) {
                    error("Failed to initialize offline Bangla+English Tesseract engine.")
                }
                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                tess.setImage(cleanBmp)

                val fullText = (tess.getUTF8Text() ?: "").trim()
                val w = cleanBmp.width.toFloat().coerceAtLeast(1f)
                val h = cleanBmp.height.toFloat().coerceAtLeast(1f)
                val boxes = ArrayList<OcrLineBox>()

                val iter = tess.resultIterator
                if (iter != null) {
                    try {
                        iter.begin()
                        val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                        do {
                            val lineText = iter.getUTF8Text(level)?.trim().orEmpty()
                            val rect = iter.getBoundingRect(level)
                            if (lineText.isNotEmpty() && rect != null) {
                                boxes.add(
                                    OcrLineBox(
                                        text = lineText,
                                        left = (rect.left / w).coerceIn(0f, 1f),
                                        top = (rect.top / h).coerceIn(0f, 1f),
                                        right = (rect.right / w).coerceIn(0f, 1f),
                                        bottom = (rect.bottom / h).coerceIn(0f, 1f),
                                    ),
                                )
                            }
                        } while (iter.next(level))
                    } finally {
                        iter.delete()
                    }
                }
                OcrResult(fullText = fullText, lines = boxes, engineUsed = OcrMode.OFFLINE_BANGLA_ENGLISH)
            } finally {
                tess.recycle()
            }
        }

    private suspend fun runMlKitLatin(cleanBmp: Bitmap): OcrResult =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(cleanBmp, 0)
            val w = cleanBmp.width.toFloat().coerceAtLeast(1f)
            val h = cleanBmp.height.toFloat().coerceAtLeast(1f)

            mlkitRecognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val rawBoxes = ArrayList<OcrLineBox>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val rect = line.boundingBox ?: continue
                            val txt = line.text.trim()
                            if (txt.isEmpty()) continue
                            rawBoxes.add(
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
                    // Sort lines naturally in reading order (row bucket top->bottom, then left->right)
                    val sorted = rawBoxes.sortedWith(
                        compareBy<OcrLineBox>({ (it.top * 45f).toInt() }, { it.left }),
                    )
                    val orderedText = sorted.joinToString("\n") { it.text }.trim()
                    if (cont.isActive) {
                        cont.resume(
                            OcrResult(
                                fullText = orderedText.ifBlank { visionText.text.trim() },
                                lines = sorted,
                                engineUsed = OcrMode.OFFLINE_FAST_LATIN,
                            ),
                        )
                    }
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
}
