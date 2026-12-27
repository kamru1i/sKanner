package me.kamrulislam.skanner.ocr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts bundled offline Bangla + English Tesseract 4/5 fast LSTM models from assets
 * into app-private filesDir/tesseract/tessdata/ on first OCR use.
 */
object TessDataManager {

    private val MODELS = listOf("ben.traineddata", "eng.traineddata")

    suspend fun ensureModelsReady(context: Context): String = withContext(Dispatchers.IO) {
        val tessRoot = File(context.filesDir, "tesseract")
        val tessDataDir = File(tessRoot, "tessdata").apply { mkdirs() }

        for (modelName in MODELS) {
            val dest = File(tessDataDir, modelName)
            if (dest.exists() && dest.length() > 100_000L) continue

            val tmp = File(tessDataDir, "$modelName.tmp")
            context.assets.open("tessdata/$modelName").use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        }
        tessRoot.absolutePath
    }
}
