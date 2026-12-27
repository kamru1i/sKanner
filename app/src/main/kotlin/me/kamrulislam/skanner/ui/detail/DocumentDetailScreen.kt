package me.kamrulislam.skanner.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.data.db.DocumentEntity
import me.kamrulislam.skanner.data.db.PageEntity
import me.kamrulislam.skanner.pdf.ExportOptions
import me.kamrulislam.skanner.pdf.PdfExporter
import me.kamrulislam.skanner.pdf.PdfMargin
import me.kamrulislam.skanner.pdf.PdfPageSize
import me.kamrulislam.skanner.pdf.PdfQualityPreset
import me.kamrulislam.skanner.pdf.ShareHelper
import me.kamrulislam.skanner.ui.ocr.OcrStudioSheet
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    container: AppContainer,
    docId: Long,
    onBack: () -> Unit,
    onAddPagesViaCamera: (isIdCard: Boolean) -> Unit,
    onEnhancePage: (pageId: Long) -> Unit,
    onImportedSinglePage: (pageId: Long) -> Unit,
    onImportedMultiplePages: (firstPageId: Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val doc by remember(docId) { container.repository.observeDocument(docId) }.collectAsState(initial = null)
    val pages by remember(docId) { container.repository.observePages(docId) }.collectAsState(initial = emptyList())
    val cloudConfig by container.cloudBackup.config.collectAsState()

    var showExportSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var mergeCandidates by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var ocrPageTarget by remember { mutableStateOf<PageEntity?>(null) }
    var deletePageTarget by remember { mutableStateOf<PageEntity?>(null) }
    var showFullDocOcrSheet by remember { mutableStateOf(false) }
    var exportOptions by remember(doc?.isIdCardMode) {
        mutableStateOf(
            ExportOptions(
                pageSize = if (doc?.isIdCardMode == true) PdfPageSize.ID_CARD_A4_2IN1 else PdfPageSize.A4,
            ),
        )
    }
    var isExporting by remember { mutableStateOf(false) }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                runCatching { container.repository.addPagesFromGalleryUris(docId, uris) }
                    .onSuccess { imported ->
                        if (imported.size == 1) {
                            onImportedSinglePage(imported.first().id)
                        } else if (imported.isNotEmpty()) {
                            onImportedMultiplePages(imported.first().id)
                        }
                    }
                    .onFailure { Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { showRenameDialog = true },
                    ) {
                        Text(
                            text = doc?.title ?: "Document",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.Edit, "Rename", modifier = Modifier.size(16.dp))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { if (pages.isNotEmpty()) showFullDocOcrSheet = true }) {
                        Icon(Icons.Rounded.TextFields, "Full Doc OCR")
                    }
                    IconButton(onClick = {
                        scope.launch {
                            mergeCandidates = container.repository.getOtherDocuments(docId)
                            showMergeDialog = true
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.MergeType, "Merge another scan")
                    }
                    IconButton(onClick = { onAddPagesViaCamera(doc?.isIdCardMode == true) }) {
                        Icon(Icons.Rounded.AddAPhoto, "Add Page")
                    }
                    IconButton(onClick = {
                        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Rounded.PhotoLibrary, "Add from Gallery")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (pages.isNotEmpty()) showExportSheet = true },
                icon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                text = { Text("Export PDF") },
            )
        },
    ) { padding ->
        if (pages.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("No pages in this document yet.")
                    Button(onClick = { onAddPagesViaCamera(doc?.isIdCardMode == true) }) {
                        Icon(Icons.Rounded.AddAPhoto, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Page")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                    PageCard(
                        page = page,
                        index = index,
                        total = pages.size,
                        isIdCardMode = doc?.isIdCardMode == true,
                        refreshKey = doc?.updatedAt ?: 0L,
                        onMoveLeft = { scope.launch { container.repository.swapPageOrders(pages, index, index - 1) } },
                        onMoveRight = { scope.launch { container.repository.swapPageOrders(pages, index, index + 1) } },
                        onOpen = { onEnhancePage(page.id) },
                        onDelete = { deletePageTarget = page },
                    )
                }
            }
        }
    }

    if (showExportSheet) {
        val estBytes = remember(pages, exportOptions) { PdfExporter.estimateFileSizeBytes(pages, exportOptions) }
        val estLabel = remember(estBytes) {
            if (estBytes >= 1_048_576L) String.format("%.2f MB", estBytes / 1_048_576.0)
            else "${(estBytes / 1024L).coerceAtLeast(1L)} KB"
        }

        ModalBottomSheet(onDismissRequest = { if (!isExporting) showExportSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Export Watermark-Free PDF", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            "~$estLabel",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Text("Page Size", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfPageSize.entries.forEach { size ->
                        FilterChip(
                            selected = exportOptions.pageSize == size,
                            onClick = { exportOptions = exportOptions.copy(pageSize = size) },
                            label = { Text(size.label, maxLines = 1) },
                        )
                    }
                }

                Text("Quality / Compression", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfQualityPreset.entries.forEach { q ->
                        FilterChip(
                            selected = exportOptions.quality == q,
                            onClick = { exportOptions = exportOptions.copy(quality = q) },
                            label = { Text("${q.label} ${q.dpiLabel}", maxLines = 1) },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Margins:", style = MaterialTheme.typography.labelMedium)
                    PdfMargin.entries.forEach { m ->
                        FilterChip(
                            selected = exportOptions.margin == m,
                            onClick = { exportOptions = exportOptions.copy(margin = m) },
                            label = { Text(m.label) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Searchable PDF (Invisible OCR Layer)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = exportOptions.searchableOcr,
                        onCheckedChange = { exportOptions = exportOptions.copy(searchableOcr = it) },
                    )
                }

                fun runExport(afterPdf: suspend (File, String) -> Unit) {
                    scope.launch {
                        isExporting = true
                        val title = doc?.title ?: "sKanner_scan"
                        runCatching {
                            val pdfFile = withContext(Dispatchers.IO) {
                                val out = container.storage.exportFile(title)
                                PdfExporter.exportPdf(out, pages, exportOptions)
                            }
                            afterPdf(pdfFile, title)
                            if (cloudConfig.autoBackupEnabled && cloudConfig.isConfigured) {
                                container.cloudBackup.backupPdf(pdfFile, title).onSuccess {
                                    container.repository.markCloudSynced(docId)
                                }
                            }
                        }.onFailure { err ->
                            Toast.makeText(context, "Export failed: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                        isExporting = false
                        showExportSheet = false
                    }
                }

                if (isExporting) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Generating crisp PDF…")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { runExport { file, title -> ShareHelper.sharePdf(context, file, title) } },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share PDF")
                        }
                        OutlinedButton(
                            onClick = {
                                runExport { file, title ->
                                    ShareHelper.savePdfToDownloads(context, file, title)
                                        .onSuccess {
                                            Toast.makeText(context, "Saved to Downloads/sKanner/$title.pdf", Toast.LENGTH_LONG).show()
                                        }
                                        .onFailure { throw it }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Downloads")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                runExport { file, title ->
                                    container.cloudBackup.backupPdf(file, title)
                                        .onSuccess { msg ->
                                            container.repository.markCloudSynced(docId)
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Configure cloud folder in Settings first.", Toast.LENGTH_LONG).show()
                                        }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Backup Cloud")
                        }
                        OutlinedButton(
                            onClick = {
                                val title = doc?.title ?: "sKanner_scan"
                                val files = pages.map { File(it.renderedPath) }.filter { it.exists() }
                                ShareHelper.shareJpegs(context, files, title)
                                showExportSheet = false
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Share JPEGs")
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && doc != null) {
        var text by remember(doc!!.id) { mutableStateOf(doc!!.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Document") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { container.repository.renameDocument(docId, text) }
                    showRenameDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } },
        )
    }

    if (showMergeDialog) {
        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            title = { Text("Merge Another Scan Into This") },
            text = {
                if (mergeCandidates.isEmpty()) {
                    Text("No other documents available to merge.")
                } else {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        mergeCandidates.forEach { other ->
                            TextButton(
                                onClick = {
                                    scope.launch { container.repository.mergeDocuments(docId, other.id) }
                                    showMergeDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${other.title} (${other.pageCount}p)", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMergeDialog = false }) { Text("Close") } },
        )
    }

    ocrPageTarget?.let { targetPage ->
        OcrStudioSheet(
            title = "Page ${targetPage.pageOrder + 1} OCR Studio",
            container = container,
            initialText = targetPage.ocrText,
            onRunOcr = { mode, key ->
                container.repository.runOcrOnPage(
                    pageId = targetPage.id,
                    mode = mode,
                    geminiApiKey = key,
                    autoRenameIfDefault = true,
                )
            },
            onSaveText = { edited ->
                container.repository.updatePageOcrText(targetPage.id, edited)
            },
            onDismiss = { ocrPageTarget = null },
        )
    }

    if (showFullDocOcrSheet) {
        val combinedExisting = remember(pages) {
            pages.mapIndexedNotNull { idx, p ->
                if (p.ocrText.isBlank()) null
                else if (pages.size == 1) p.ocrText else "--- Page ${idx + 1} ---\n${p.ocrText}"
            }.joinToString("\n\n")
        }
        OcrStudioSheet(
            title = "Full Doc OCR (${pages.size} pages)",
            container = container,
            initialText = combinedExisting,
            autoRunIfBlank = combinedExisting.isBlank(),
            allowSaveEdits = false,
            onRunOcr = { mode, key ->
                container.repository.runOcrOnDocument(docId, mode, key)
            },
            onDismiss = { showFullDocOcrSheet = false },
        )
    }

    deletePageTarget?.let { pageToDelete ->
        AlertDialog(
            onDismissRequest = { deletePageTarget = null },
            title = { Text("Delete page ${pageToDelete.pageOrder + 1}?") },
            text = { Text("This scanned page will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletePageTarget = null
                        scope.launch { container.repository.deletePage(pageToDelete) }
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePageTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PageCard(
    page: PageEntity,
    index: Int,
    total: Int,
    isIdCardMode: Boolean,
    refreshKey: Long,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val badgeText = if (isIdCardMode && index < 2) {
        if (index == 0) "Front" else "Back"
    } else {
        String.format("%02d", index + 1)
    }
    Card(shape = RoundedCornerShape(14.dp)) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onOpen),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(page.renderedPath))
                        .setParameter("ts", "${refreshKey}_${page.filterType}_${page.brightness}_${page.contrast}_${page.sharpness}_${page.shadowClean}_${page.cropPointsJson.hashCode()}_${page.rotationDeg}")
                        .crossfade(true)
                        .build(),
                    contentDescription = "Page ${index + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                ) {
                    Text(
                        badgeText,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (page.ocrText.isNotBlank()) {
                    Surface(
                        color = Color(0xFF006A60).copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    ) {
                        Text(
                            "OCR",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            // Clean CamScanner outer card footer: reorder arrows (if >1 page) + Delete
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (total > 1) {
                    Row {
                        IconButton(onClick = onMoveLeft, enabled = index > 0, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Move earlier", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onMoveRight, enabled = index < total - 1, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Move later", modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    Text(
                        text = "Tap to edit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
