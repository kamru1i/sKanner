package me.kamrulislam.skanner.ocr

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional zero-server Gemini 2.5 Flash Vision OCR client using the user's own free
 * Google AI Studio API key. Delivers near-100% accuracy on mixed Bangla/English documents,
 * NID cards, deeds, tables, receipts, and handwritten notes.
 */
class OcrPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("skanner_ocr_prefs", Context.MODE_PRIVATE)

    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI, value.trim()).apply()

    var preferredMode: OcrMode
        get() {
            val raw = prefs.getString(KEY_MODE, OcrMode.OFFLINE_BANGLA_ENGLISH.name)
            return runCatching { OcrMode.valueOf(raw ?: "") }
                .getOrDefault(OcrMode.OFFLINE_BANGLA_ENGLISH)
        }
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    companion object {
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_MODE = "preferred_ocr_mode"
    }
}

object GeminiVisionOcrClient {

    private const val ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"

    private const val PROMPT =
        "Transcribe ALL text visible in this scanned document accurately. " +
            "Preserve exact Bangla (বাংলা), English, numbers, punctuation, line breaks, and table layout. " +
            "Output ONLY the extracted document text with no extra commentary or markdown fences."

    suspend fun transcribe(bitmap: Bitmap, apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val key = apiKey.trim()
            require(key.isNotEmpty()) {
                "Add a free Google AI Studio Gemini API key first to use AI Ultra OCR."
            }

            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val payload = """
                {
                  "contents": [{
                    "parts": [
                      {"text": "${escapeJson(PROMPT)}"},
                      {"inline_data": {"mime_type": "image/jpeg", "data": "$b64"}}
                    ]
                  }],
                  "generationConfig": {"temperature": 0.0}
                }
            """.trimIndent()

            val url = URL("$ENDPOINT?key=$key")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 45_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = (if (code in 200..299) conn.inputStream else conn.errorStream)
                val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
                if (code !in 200..299) {
                    error("Gemini OCR error (HTTP $code): ${body.take(180)}")
                }
                extractFirstText(body) ?: error("No text returned by Gemini Vision.")
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun extractFirstText(json: String): String? {
        val marker = """"text""""
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        val colonIdx = json.indexOf(':', idx + marker.length)
        if (colonIdx < 0) return null
        val startQuote = json.indexOf('"', colonIdx + 1)
        if (startQuote < 0) return null

        val sb = StringBuilder()
        var i = startQuote + 1
        while (i < json.length) {
            val ch = json[i]
            if (ch == '\\' && i + 1 < json.length) {
                when (val next = json[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'u' -> {
                        if (i + 5 < json.length) {
                            val hex = json.substring(i + 2, i + 6)
                            val codePoint = hex.toIntOrNull(16)
                            if (codePoint != null) sb.append(codePoint.toChar())
                            i += 6
                        } else {
                            i += 2
                        }
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else if (ch == '"') {
                break
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString().trim()
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
