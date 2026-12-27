package me.kamrulislam.skanner.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import me.kamrulislam.skanner.cv.AspectPreset
import me.kamrulislam.skanner.cv.DocumentFilters
import me.kamrulislam.skanner.cv.DocumentQuadDetector
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.cv.FilterSettings
import me.kamrulislam.skanner.cv.FilterType
import me.kamrulislam.skanner.cv.NormalizedQuad
import me.kamrulislam.skanner.cv.PerspectiveWarper
import me.kamrulislam.skanner.data.db.DocumentDao
import me.kamrulislam.skanner.data.db.DocumentEntity
import me.kamrulislam.skanner.data.db.FolderEntity
import me.kamrulislam.skanner.data.db.PageEntity
import me.kamrulislam.skanner.data.storage.FileStorageManager
import me.kamrulislam.skanner.ocr.OcrEngine
import me.kamrulislam.skanner.ocr.OcrLineBox
import me.kamrulislam.skanner.ocr.OcrMode
import me.kamrulislam.skanner.ocr.SmartTitleHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(
    private val appContext: Context,
    private val dao: DocumentDao,
    val storage: FileStorageManager,
) {

    fun observeFolders(): Flow<List<FolderEntity>> = dao.observeFolders()

    fun observeDocuments(query: String, folderId: Long?): Flow<List<DocumentEntity>> =
        dao.observeDocuments(query.trim(), folderId)

    fun observeDocument(docId: Long): Flow<DocumentEntity?> = dao.observeDocument(docId)

    fun observePages(docId: Long): Flow<List<PageEntity>> = dao.observePages(docId)

    fun observePage(pageId: Long): Flow<PageEntity?> = dao.observePage(pageId)

    suspend fun getDocument(docId: Long): DocumentEntity? = withContext(Dispatchers.IO) {
        dao.getDocument(docId)
    }

    suspend fun getPages(docId: Long): List<PageEntity> = withContext(Dispatchers.IO) {
        dao.getPages(docId)
    }

    suspend fun getPage(pageId: Long): PageEntity? = withContext(Dispatchers.IO) {
        dao.getPage(pageId)
    }

    suspend fun getOtherDocuments(excludeId: Long): List<DocumentEntity> = withContext(Dispatchers.IO) {
        dao.getOtherDocuments(excludeId)
    }

    suspend fun ensureDefaultFolders() = withContext(Dispatchers.IO) {
        if (dao.countFolders() == 0) {
            listOf("ID Cards", "Receipts", "Official").forEach { name ->
                dao.insertFolder(FolderEntity(name = name))
            }
        }
    }

    suspend fun createFolder(name: String): Long = withContext(Dispatchers.IO) {
        dao.insertFolder(FolderEntity(name = name.trim()))
    }

    suspend fun deleteFolder(folderId: Long) = withContext(Dispatchers.IO) {
        dao.deleteFolder(folderId)
    }

    suspend fun createDocument(isIdCardMode: Boolean = false, title: String? = null): Long =
        withContext(Dispatchers.IO) {
            val defaultTitle = title ?: if (isIdCardMode) {
                "ID_${SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())}"
            } else {
                SmartTitleHelper.suggestTitle("", System.currentTimeMillis())
            }
            val now = System.currentTimeMillis()
            dao.insertDocument(
                DocumentEntity(
                    title = defaultTitle,
                    createdAt = now,
                    updatedAt = now,
                    isIdCardMode = isIdCardMode,
                ),
            )
        }

    suspend fun renameDocument(docId: Long, title: String) = withContext(Dispatchers.IO) {
        if (title.isNotBlank()) dao.renameDocument(docId, title.trim())
    }

    suspend fun moveDocumentToFolder(docId: Long, folderId: Long?) = withContext(Dispatchers.IO) {
        dao.moveDocumentToFolder(docId, folderId)
    }

    suspend fun markCloudSynced(docId: Long) = withContext(Dispatchers.IO) {
        dao.markCloudSynced(docId, System.currentTimeMillis())
    }

    suspend fun deleteDocument(docId: Long) = withContext(Dispatchers.IO) {
        dao.deleteDocument(docId)
        storage.deleteDocumentDir(docId)
    }

    suspend fun deletePage(page: PageEntity) = withContext(Dispatchers.IO) {
        dao.deletePage(page.id)
        storage.deletePageFiles(page)
        // Re-index remaining pages cleanly
        val remaining = dao.getPages(page.documentId)
        remaining.forEachIndexed { idx, p ->
            if (p.pageOrder != idx) dao.updatePage(p.copy(pageOrder = idx))
        }
        dao.refreshDocumentSummary(page.documentId)
    }

    suspend fun swapPageOrders(pages: List<PageEntity>, fromIdx: Int, toIdx: Int) = withContext(Dispatchers.IO) {
        if (fromIdx !in pages.indices || toIdx !in pages.indices || fromIdx == toIdx) return@withContext
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIdx)
        mutable.add(toIdx, item)
        mutable.forEachIndexed { idx, p ->
            dao.updatePage(p.copy(pageOrder = idx))
        }
        dao.refreshDocumentSummary(pages.first().documentId)
    }

    suspend fun mergeDocuments(targetDocId: Long, sourceDocId: Long) = withContext(Dispatchers.IO) {
        if (targetDocId == sourceDocId) return@withContext
        val existingTarget = dao.getPages(targetDocId)
        val sourcePages = dao.getPages(sourceDocId)
        var order = existingTarget.size
        for (p in sourcePages) {
            dao.insertPage(p.copy(id = 0, documentId = targetDocId, pageOrder = order++))
        }
        dao.deleteDocument(sourceDocId)
        dao.refreshDocumentSummary(targetDocId)
    }

    /**
     * Ingests a captured JPEG file, normalizes EXIF upright, auto-detects edges,
     * creates raw/warped/rendered files, and returns the created PageEntity.
     */
    suspend fun addPageFromCaptureFile(
        docId: Long,
        tempFile: File,
        liveQuadHint: NormalizedQuad? = null,
        cornerRatioHint: Double = 1.0,
        preset: AspectPreset = AspectPreset.AUTO_TRUE,
        defaultFilter: FilterType = FilterType.AUTO_ENHANCE,
        autoWarpNow: Boolean = true,
    ): PageEntity = withContext(Dispatchers.Default) {
        val tag = UUID.randomUUID().toString().take(8)
        val rawFile = storage.rawFile(docId, tag)
        val warpedFile = storage.warpedFile(docId, tag)
        val renderedFile = storage.renderedFile(docId, tag)

        val upright = ExifBitmapLoader.loadUprightBitmap(tempFile, maxLongEdge = 3200)
        runCatching { tempFile.delete() }
        try {
            storage.saveBitmapAsJpeg(upright, rawFile, quality = 94)
            val quad = liveQuadHint
                ?: runCatching { DocumentQuadDetector.detectFromBitmap(upright) }.getOrNull()
                ?: NormalizedQuad.DEFAULT_INSET

            val warped = if (autoWarpNow) {
                runCatching {
                    PerspectiveWarper.warp(upright, quad, preset, maxLongEdge = 3200, cornerRatioHint = cornerRatioHint)
                }.getOrElse { upright.copy(Bitmap.Config.ARGB_8888, false) }
            } else {
                upright.copy(Bitmap.Config.ARGB_8888, false)
            }
            try {
                storage.saveBitmapAsJpeg(warped, warpedFile, quality = 94)
                val settings = FilterSettings(filterType = defaultFilter)
                val rendered = runCatching { DocumentFilters.apply(warped, settings) }
                    .getOrElse { warped.copy(Bitmap.Config.ARGB_8888, false) }
                try {
                    storage.saveBitmapAsJpeg(rendered, renderedFile, quality = 90)
                } finally {
                    if (rendered !== warped) rendered.recycle()
                }
            } finally {
                if (warped !== upright) warped.recycle()
            }

            val existing = dao.getPages(docId)
            val entity = PageEntity(
                documentId = docId,
                pageOrder = existing.size,
                rawPath = rawFile.absolutePath,
                warpedPath = warpedFile.absolutePath,
                renderedPath = renderedFile.absolutePath,
                cropPointsJson = quad.toJson(),
                filterType = defaultFilter.name,
                shadowClean = 80f,
            )
            val newId = dao.insertPage(entity)
            dao.refreshDocumentSummary(docId)
            entity.copy(id = newId)
        } finally {
            upright.recycle()
        }
    }

    suspend fun addPagesFromGalleryUris(
        docId: Long,
        uris: List<Uri>,
        defaultFilter: FilterType = FilterType.AUTO_ENHANCE,
    ): List<PageEntity> = withContext(Dispatchers.Default) {
        uris.map { uri ->
            val temp = storage.createTempCaptureFile()
            storage.importUriAsUprightJpeg(uri, temp, maxLongEdge = 3200)
            addPageFromCaptureFile(
                docId = docId,
                tempFile = temp,
                liveQuadHint = null,
                defaultFilter = defaultFilter,
                autoWarpNow = true,
            )
        }
    }

    /**
     * Re-warps a page from its preserved `rawPath` using user-adjusted corners + aspect preset,
     * then re-applies its stored non-destructive filter settings.
     */
    suspend fun recropAndWarpPage(
        pageId: Long,
        quad: NormalizedQuad,
        rotationSteps90: Int,
        preset: AspectPreset,
    ): PageEntity = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: error("Page $pageId not found")
        var base = ExifBitmapLoader.loadUprightBitmap(File(page.rawPath), maxLongEdge = 3200)
        val rotSteps = ((rotationSteps90 % 4) + 4) % 4
        var workingQuad = quad
        repeat(rotSteps) {
            base = ExifBitmapLoader.rotateBitmap90(base)
        }
        try {
            // Save rotated raw if user rotated so future re-crops match upright orientation
            if (rotSteps > 0) {
                storage.saveBitmapAsJpeg(base, File(page.rawPath), quality = 94)
            }
            val warped = PerspectiveWarper.warp(base, workingQuad, preset, maxLongEdge = 3200)
            try {
                storage.saveBitmapAsJpeg(warped, File(page.warpedPath), quality = 94)
                val filter = runCatching { FilterType.valueOf(page.filterType) }.getOrDefault(FilterType.AUTO_ENHANCE)
                val settings = FilterSettings(filter, page.brightness, page.contrast, page.sharpness, page.shadowClean)
                val rendered = DocumentFilters.apply(warped, settings)
                try {
                    storage.saveBitmapAsJpeg(rendered, File(page.renderedPath), quality = 90)
                } finally {
                    rendered.recycle()
                }
            } finally {
                warped.recycle()
            }

            val updated = page.copy(
                cropPointsJson = workingQuad.toJson(),
                rotationDeg = (page.rotationDeg + rotSteps * 90) % 360,
            )
            dao.updatePage(updated)
            dao.refreshDocumentSummary(page.documentId)
            updated
        } finally {
            base.recycle()
        }
    }

    /**
     * Rotates a page 90° clockwise non-destructively (updates raw, crop quad, warped, and rendered).
     */
    suspend fun rotatePage90Clockwise(pageId: Long): PageEntity = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: error("Page $pageId not found")
        val rawRotated = ExifBitmapLoader.rotateBitmap90(
            ExifBitmapLoader.loadUprightBitmap(File(page.rawPath), maxLongEdge = 3200),
        )
        try {
            storage.saveBitmapAsJpeg(rawRotated, File(page.rawPath), quality = 94)
        } finally {
            rawRotated.recycle()
        }

        val warpedRotated = ExifBitmapLoader.rotateBitmap90(
            ExifBitmapLoader.loadUprightBitmap(File(page.warpedPath), maxLongEdge = 3200),
        )
        try {
            storage.saveBitmapAsJpeg(warpedRotated, File(page.warpedPath), quality = 94)
            val filter = runCatching { FilterType.valueOf(page.filterType) }.getOrDefault(FilterType.AUTO_ENHANCE)
            val settings = FilterSettings(filter, page.brightness, page.contrast, page.sharpness, page.shadowClean)
            val rendered = DocumentFilters.apply(warpedRotated, settings)
            try {
                storage.saveBitmapAsJpeg(rendered, File(page.renderedPath), quality = 90)
            } finally {
                rendered.recycle()
            }
        } finally {
            warpedRotated.recycle()
        }

        val rotatedQuad = NormalizedQuad.fromJson(page.cropPointsJson).rotate90Clockwise()
        val updated = page.copy(
            cropPointsJson = rotatedQuad.toJson(),
            rotationDeg = (page.rotationDeg + 90) % 360,
        )
        dao.updatePage(updated)
        dao.refreshDocumentSummary(page.documentId)
        updated
    }

    suspend fun applyFilterToPage(pageId: Long, settings: FilterSettings): PageEntity =
        withContext(Dispatchers.Default) {
            val page = dao.getPage(pageId) ?: error("Page $pageId not found")
            val warped = ExifBitmapLoader.loadUprightBitmap(File(page.warpedPath), maxLongEdge = 3200)
            try {
                val rendered = DocumentFilters.apply(warped, settings)
                try {
                    storage.saveBitmapAsJpeg(rendered, File(page.renderedPath), quality = 90)
                } finally {
                    rendered.recycle()
                }
            } finally {
                warped.recycle()
            }
            val updated = page.copy(
                filterType = settings.filterType.name,
                brightness = settings.brightness,
                contrast = settings.contrast,
                sharpness = settings.sharpness,
                shadowClean = settings.shadowClean,
            )
            dao.updatePage(updated)
            dao.refreshDocumentSummary(page.documentId)
            updated
        }

    suspend fun applyFilterToAllPages(docId: Long, settings: FilterSettings) =
        withContext(Dispatchers.Default) {
            val pages = dao.getPages(docId)
            pages.forEach { applyFilterToPage(it.id, settings) }
        }

    suspend fun updatePageOcrText(pageId: Long, editedText: String) = withContext(Dispatchers.IO) {
        val page = dao.getPage(pageId) ?: return@withContext
        dao.updatePage(page.copy(ocrText = editedText.trim()))
    }

    suspend fun runOcrOnPage(
        pageId: Long,
        mode: OcrMode = OcrMode.OFFLINE_BANGLA_ENGLISH,
        geminiApiKey: String = "",
        autoRenameIfDefault: Boolean = true,
    ): String = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: return@withContext ""
        val bmp = ExifBitmapLoader.loadUprightBitmap(File(page.renderedPath), maxLongEdge = 2400)
        try {
            val result = OcrEngine.recognize(appContext, bmp, mode, geminiApiKey)
            val jsonBoxes = if (result.lines.isNotEmpty()) OcrLineBox.listToJson(result.lines) else page.ocrBlocksJson
            dao.updatePage(page.copy(ocrText = result.fullText, ocrBlocksJson = jsonBoxes))
            if (autoRenameIfDefault && result.fullText.isNotBlank()) {
                val doc = dao.getDocument(page.documentId)
                if (doc != null && doc.title.startsWith("sKanner_") && page.pageOrder == 0) {
                    val suggested = SmartTitleHelper.suggestTitle(result.fullText, doc.createdAt)
                    dao.renameDocument(doc.id, suggested)
                }
            }
            result.fullText
        } finally {
            bmp.recycle()
        }
    }

    suspend fun runOcrOnDocument(
        docId: Long,
        mode: OcrMode = OcrMode.OFFLINE_BANGLA_ENGLISH,
        geminiApiKey: String = "",
    ): String = withContext(Dispatchers.Default) {
        val pages = dao.getPages(docId)
        if (pages.isEmpty()) return@withContext ""
        pages.mapIndexed { idx, p ->
            val txt = runOcrOnPage(
                pageId = p.id,
                mode = mode,
                geminiApiKey = geminiApiKey,
                autoRenameIfDefault = idx == 0,
            )
            if (pages.size == 1) txt else "--- Page ${idx + 1} ---\n$txt"
        }.joinToString("\n\n").trim()
    }
}
