package me.kamrulislam.skanner.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.data.db.PageEntity
import java.io.File
import java.io.FileOutputStream

/**
 * Manages non-destructive app-private storage:
 *   filesDir/documents/<docId>/page_<pageId>_raw.jpg
 *   filesDir/documents/<docId>/page_<pageId>_warped.jpg
 *   filesDir/documents/<docId>/page_<pageId>_rendered.jpg
 */
class FileStorageManager(private val context: Context) {

    val documentsRoot: File
        get() = File(context.filesDir, "documents").apply { mkdirs() }

    val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    fun documentDir(docId: Long): File =
        File(documentsRoot, docId.toString()).apply { mkdirs() }

    fun rawFile(docId: Long, tag: String): File =
        File(documentDir(docId), "page_${tag}_raw.jpg")

    fun warpedFile(docId: Long, tag: String): File =
        File(documentDir(docId), "page_${tag}_warped.jpg")

    fun renderedFile(docId: Long, tag: String): File =
        File(documentDir(docId), "page_${tag}_rendered.jpg")

    fun exportFile(displayName: String): File {
        val safe = displayName.replace(Regex("""[\\/:*?"<>|]+"""), "_").trim().ifEmpty { "sKanner_scan" }
        val finalName = if (safe.endsWith(".pdf", ignoreCase = true)) safe else "$safe.pdf"
        return File(exportsDir, finalName)
    }

    fun saveBitmapAsJpeg(bitmap: Bitmap, dest: File, quality: Int = 92): File {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 100), out)
            out.flush()
        }
        return dest
    }

    fun importUriAsUprightJpeg(uri: Uri, dest: File, maxLongEdge: Int = 3200): File {
        val bmp = ExifBitmapLoader.loadUprightBitmap(context, uri, maxLongEdge)
        try {
            return saveBitmapAsJpeg(bmp, dest, quality = 94)
        } finally {
            bmp.recycle()
        }
    }

    fun normalizeFileAsUprightJpeg(src: File, dest: File, maxLongEdge: Int = 3200): File {
        val bmp = ExifBitmapLoader.loadUprightBitmap(src, maxLongEdge)
        try {
            return saveBitmapAsJpeg(bmp, dest, quality = 94)
        } finally {
            bmp.recycle()
        }
    }

    fun deleteDocumentDir(docId: Long) {
        val dir = File(documentsRoot, docId.toString())
        if (dir.exists()) dir.deleteRecursively()
    }

    fun deletePageFiles(page: PageEntity) {
        listOf(page.rawPath, page.warpedPath, page.renderedPath).distinct().forEach { path ->
            runCatching { File(path).delete() }
        }
    }

    fun createTempCaptureFile(): File {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        return File(dir, "cap_${System.currentTimeMillis()}.jpg")
    }
}
