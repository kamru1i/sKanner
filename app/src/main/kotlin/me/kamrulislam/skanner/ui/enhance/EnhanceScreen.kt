package me.kamrulislam.skanner.ui.enhance

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.EnhanceContinuation
import me.kamrulislam.skanner.cv.DocumentFilters
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.cv.FilterSettings
import me.kamrulislam.skanner.cv.FilterType
import me.kamrulislam.skanner.pdf.ShareHelper
import me.kamrulislam.skanner.ui.ocr.OcrStudioSheet
import me.kamrulislam.skanner.ui.theme.BlurRed
import me.kamrulislam.skanner.ui.theme.SharpGreen
import java.io.File
import kotlin.math.roundToInt

/**
 * CamScanner-style All-in-One Full-Screen Page Viewer & Editor.
 * Contains every editing tool directly inside the open photo view:
 *   - In-place page switcher (< Page X / N >)
 *   - Pinch-to-zoom & double-tap zoom preview + Hold: Original compare
 *   - Filter carousel (Auto Scan, Clean Color, Magic Color, Lighten, Grayscale Pro, Crisp B&W, Original)
 *   - 5-Tool Bottom Dock: Crop | Rotate | Adjust | OCR | Delete
 *   - Top bar Share & Save
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhanceScreen(
    container: AppContainer,
    docId: Long,
    pageId: Long,
    continuation: EnhanceContinuation = EnhanceContinuation.EDIT_EXISTING,
    onBack: () -> Unit,
    onCropCurrentPage: (pageId: Long, isIdCard: Boolean) -> Unit,
    onRetake: (() -> Unit)? = null,
    onContinueNextCapture: (() -> Unit)? = null,
    onDocumentEmpty: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val doc by remember(docId) { container.repository.observeDocument(docId) }.collectAsState(initial = null)
    val pages by remember(docId) { container.repository.observePages(docId) }.collectAsState(initial = emptyList())

    var currentPageId by rememberSaveable(pageId) { mutableLongStateOf(pageId) }
    val livePage by remember(currentPageId) {
        container.repository.observePage(currentPageId)
    }.collectAsState(initial = null)

    val currentIndex = pages.indexOfFirst { it.id == currentPageId }

    var basePreview by remember { mutableStateOf<Bitmap?>(null) }
    val fastPreview = remember(basePreview) {
        basePreview?.let { ExifBitmapLoader.downscaleForPreview(it, 780) }
    }
    val thumbSource = remember(basePreview) {
        basePreview?.let { ExifBitmapLoader.downscaleForPreview(it, 180) }
    }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var thumbnails by remember { mutableStateOf<Map<FilterType, Bitmap>>(emptyMap()) }
    var settings by remember { mutableStateOf(FilterSettings()) }
    var savedSettings by remember { mutableStateOf(FilterSettings()) }
    var showSliders by remember { mutableStateOf(false) }
    var applyToAll by remember { mutableStateOf(false) }
    var holdingOriginal by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var currentOcrText by remember { mutableStateOf("") }

    // Pinch-to-zoom & pan state
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
        zoomScale = nextScale
        panOffset = if (nextScale <= 1.02f) {
            Offset.Zero
        } else {
            panOffset + panChange
        }
    }

    // Reload preview whenever page changes OR after Crop/Rotate/AspectPreset rewrites warpedPath
    val warpedMtime = remember(livePage?.warpedPath, livePage?.cropPointsJson, livePage?.rotationDeg, doc?.updatedAt) {
        livePage?.warpedPath?.let { File(it).lastModified() } ?: 0L
    }
    val reloadKey = "${currentPageId}_${livePage?.cropPointsJson.orEmpty()}_${livePage?.rotationDeg ?: -1}_$warpedMtime"
    LaunchedEffect(reloadKey) {
        val page = container.repository.getPage(currentPageId) ?: return@LaunchedEffect
        val loadedFilter = runCatching { FilterType.valueOf(page.filterType) }.getOrDefault(FilterType.AUTO_ENHANCE)
        val initial = FilterSettings(loadedFilter, page.brightness, page.contrast, page.sharpness, page.shadowClean)
        settings = initial
        savedSettings = initial
        currentOcrText = page.ocrText
        zoomScale = 1f
        panOffset = Offset.Zero

        val preview = withContext(Dispatchers.IO) {
            ExifBitmapLoader.loadUprightBitmap(File(page.warpedPath), maxLongEdge = 1200)
        }
        thumbnails = emptyMap()
        renderedPreview = null
        basePreview = preview
    }

    // Tier 1 (0ms 120-FPS GPU): apply Brightness & Contrast directly via ColorMatrix
    val liveToneColorFilter = remember(holdingOriginal, settings.brightness, settings.contrast) {
        if (holdingOriginal || (settings.brightness == 0f && settings.contrast == 1.0f)) {
            null
        } else {
            val c = settings.contrast
            val off = settings.toneOffset()
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, off,
                        0f, c, 0f, 0f, off,
                        0f, 0f, c, 0f, off,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
    }

    // Tier 2 (Non-cancelling conflated OpenCV worker): continuously stream frames while sliding Shadow/Sharpness
    LaunchedEffect(basePreview, fastPreview) {
        val src = fastPreview ?: return@LaunchedEffect
        snapshotFlow {
            Triple(settings.filterType, settings.shadowClean.roundToInt(), settings.sharpness.roundToInt())
        }
            .distinctUntilChanged()
            .conflate()
            .collect { (fType, shadowInt, sharpInt) ->
                val neutralTone = FilterSettings(
                    filterType = fType,
                    brightness = 0f,
                    contrast = 1.0f,
                    sharpness = sharpInt.toFloat(),
                    shadowClean = shadowInt.toFloat(),
                )
                val out = withContext(Dispatchers.Default) {
                    runCatching { DocumentFilters.apply(src, neutralTone) }.getOrElse { src }
                }
                renderedPreview = out
            }
    }

    // Quiet hi-res (1200px) polish once sliding settles — never blanks renderedPreview
    LaunchedEffect(basePreview, settings.filterType, settings.shadowClean.roundToInt(), settings.sharpness.roundToInt()) {
        val src = basePreview ?: return@LaunchedEffect
        delay(180)
        val neutralTone = FilterSettings(
            filterType = settings.filterType,
            brightness = 0f,
            contrast = 1.0f,
            sharpness = settings.sharpness.roundToInt().toFloat(),
            shadowClean = settings.shadowClean.roundToInt().toFloat(),
        )
        renderedPreview = withContext(Dispatchers.Default) {
            runCatching { DocumentFilters.apply(src, neutralTone) }.getOrElse { src }
        }
    }

    // Filter preset thumbnails: instant on page load, debounced when shadowClean slider moves
    LaunchedEffect(thumbSource, settings.shadowClean.roundToInt()) {
        val src = thumbSource ?: return@LaunchedEffect
        if (thumbnails.isNotEmpty()) {
            delay(220)
        }
        val shadowVal = settings.shadowClean.roundToInt().toFloat()
        val generated = withContext(Dispatchers.Default) {
            FilterType.entries.associateWith { f ->
                DocumentFilters.apply(src, FilterSettings(filterType = f, shadowClean = shadowVal))
            }
        }
        thumbnails = generated
    }

    suspend fun flushCurrentFilterIfDirty() {
        if (settings != savedSettings) {
            runCatching {
                container.repository.applyFilterToPage(currentPageId, settings)
                savedSettings = settings
            }
        }
    }

    fun saveAndRun(afterSave: () -> Unit) {
        scope.launch {
            isBusy = true
            runCatching {
                if (applyToAll) {
                    container.repository.applyFilterToAllPages(docId, settings)
                } else {
                    container.repository.applyFilterToPage(currentPageId, settings)
                }
                savedSettings = settings
            }.onSuccess {
                isBusy = false
                afterSave()
            }.onFailure { err ->
                isBusy = false
                Toast.makeText(context, "Save failed: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun switchToPage(targetId: Long) {
        if (targetId == currentPageId || isBusy) return
        scope.launch {
            isBusy = true
            flushCurrentFilterIfDirty()
            currentPageId = targetId
            isBusy = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (pages.size > 1 && currentIndex >= 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = currentIndex > 0 && !isBusy,
                                onClick = { switchToPage(pages[currentIndex - 1].id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous page")
                            }
                            Text(
                                text = if (doc?.isIdCardMode == true && currentIndex < 2) {
                                    if (currentIndex == 0) "Front (1/${pages.size})" else "Back (2/${pages.size})"
                                } else {
                                    "Page ${currentIndex + 1}/${pages.size}"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            IconButton(
                                enabled = currentIndex < pages.size - 1 && !isBusy,
                                onClick = { switchToPage(pages[currentIndex + 1].id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next page")
                            }
                        }
                    } else {
                        Text(
                            text = doc?.title ?: "Edit Scan",
                            maxLines = 1,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    val actionReady = !isBusy && basePreview != null
                    when (continuation) {
                        EnhanceContinuation.ID_CARD_FRONT_CAPTURE -> {
                            TextButton(
                                enabled = actionReady,
                                onClick = { saveAndRun(onDone) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text("Save 1-Side", maxLines = 1)
                            }
                            Button(
                                enabled = actionReady,
                                onClick = { saveAndRun { onContinueNextCapture?.invoke() ?: onDone() } },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                if (isBusy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                else Text("Next: Back", maxLines = 1)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp))
                            }
                        }
                        EnhanceContinuation.BATCH_CAPTURE -> {
                            OutlinedButton(
                                enabled = actionReady,
                                onClick = { saveAndRun { onContinueNextCapture?.invoke() ?: onDone() } },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 6.dp),
                            ) {
                                Text("Next Scan", maxLines = 1)
                            }
                            Button(
                                enabled = actionReady,
                                onClick = { saveAndRun(onDone) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                if (isBusy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                else Icon(Icons.Rounded.Check, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save (${pages.size.coerceAtLeast(1)})", maxLines = 1)
                            }
                        }
                        EnhanceContinuation.SINGLE_CAPTURE,
                        EnhanceContinuation.EDIT_EXISTING,
                        -> {
                            IconButton(
                                enabled = !isBusy && livePage != null,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        flushCurrentFilterIfDirty()
                                        val p = container.repository.getPage(currentPageId)
                                        isBusy = false
                                        if (p != null) {
                                            val f = File(p.renderedPath)
                                            if (f.exists()) ShareHelper.shareJpegs(context, listOf(f), doc?.title ?: "sKanner")
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Share, "Share page")
                            }

                            Button(
                                enabled = actionReady,
                                onClick = { saveAndRun(onDone) },
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                if (isBusy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                else Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save", maxLines = 1)
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .padding(top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showSliders) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            "Shadow Clean (${settings.shadowClean.roundToInt()}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SharpGreen,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Slider(
                            value = settings.shadowClean,
                            valueRange = 0f..100f,
                            onValueChange = { settings = settings.copy(shadowClean = it) },
                        )
                        Text("Brightness (${settings.brightness.roundToInt()})", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = settings.brightness,
                            valueRange = -50f..50f,
                            onValueChange = { settings = settings.copy(brightness = it) },
                        )
                        Text("Contrast (${String.format("%.2f", settings.contrast)}x)", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = settings.contrast,
                            valueRange = 0.5f..2.0f,
                            onValueChange = { settings = settings.copy(contrast = it) },
                        )
                        Text("Sharpness (${settings.sharpness.roundToInt()})", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = settings.sharpness,
                            valueRange = 0f..100f,
                            onValueChange = { settings = settings.copy(sharpness = it) },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Apply to all pages in document", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = applyToAll, onCheckedChange = { applyToAll = it })
                        }
                    }
                }

                // Filter Preset Strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(FilterType.entries) { filter ->
                        val selected = settings.filterType == filter
                        val thumb = thumbnails[filter]
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                settings = settings.copy(filterType = filter)
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 58.dp, height = 72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) SharpGreen else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = filter.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = filter.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) SharpGreen else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // CamScanner-style Bottom Dock: Crop | Rotate | Adjust | OCR | [Retake] | Delete
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorDockItem(
                        icon = Icons.Rounded.Crop,
                        label = "Crop",
                        enabled = !isBusy && basePreview != null,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                flushCurrentFilterIfDirty()
                                isBusy = false
                                onCropCurrentPage(currentPageId, doc?.isIdCardMode == true)
                            }
                        },
                    )
                    EditorDockItem(
                        icon = Icons.AutoMirrored.Rounded.RotateRight,
                        label = "Rotate",
                        enabled = !isBusy && basePreview != null,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                flushCurrentFilterIfDirty()
                                runCatching { container.repository.rotatePage90Clockwise(currentPageId) }
                                    .onFailure { Toast.makeText(context, "Rotate failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                isBusy = false
                            }
                        },
                    )
                    EditorDockItem(
                        icon = Icons.Rounded.Tune,
                        label = "Adjust",
                        selected = showSliders,
                        onClick = { showSliders = !showSliders },
                    )
                    EditorDockItem(
                        icon = Icons.Rounded.TextFields,
                        label = "OCR",
                        enabled = !isBusy && basePreview != null,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                flushCurrentFilterIfDirty()
                                isBusy = false
                                showOcrSheet = true
                            }
                        },
                    )
                    if (onRetake != null) {
                        EditorDockItem(
                            icon = Icons.Rounded.CameraAlt,
                            label = "Retake",
                            enabled = !isBusy,
                            onClick = onRetake,
                        )
                    }
                    EditorDockItem(
                        icon = Icons.Rounded.Delete,
                        label = "Delete",
                        tint = BlurRed,
                        enabled = !isBusy && livePage != null,
                        onClick = { showDeleteConfirm = true },
                    )
                }
            }
        },
    ) { padding ->
        val displayBmp = if (holdingOriginal) basePreview else (renderedPreview ?: basePreview)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF101314))
                .clipToBounds()
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (displayBmp == null) {
                CircularProgressIndicator()
            } else {
                Image(
                    bitmap = displayBmp.asImageBitmap(),
                    contentDescription = "Enhanced scan preview",
                    contentScale = ContentScale.Fit,
                    colorFilter = liveToneColorFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(state = transformState)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoomScale > 1.2f) {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        zoomScale = 2.4f
                                    }
                                },
                            )
                        }
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = panOffset.x
                            translationY = panOffset.y
                        },
                )

                // Floating Hold: Original compare pill
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    holdingOriginal = true
                                    tryAwaitRelease()
                                    holdingOriginal = false
                                },
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Compare, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (holdingOriginal) "Original" else "Hold: Original",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }

    if (showOcrSheet) {
        OcrStudioSheet(
            title = "OCR Studio",
            container = container,
            initialText = currentOcrText,
            onRunOcr = { mode, key ->
                val extracted = container.repository.runOcrOnPage(
                    pageId = currentPageId,
                    mode = mode,
                    geminiApiKey = key,
                    autoRenameIfDefault = true,
                )
                currentOcrText = extracted
                extracted
            },
            onSaveText = { edited ->
                currentOcrText = edited
                container.repository.updatePageOcrText(currentPageId, edited)
            },
            onDismiss = { showOcrSheet = false },
        )
    }

    if (showDeleteConfirm) {
        val target = livePage
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this page?") },
            text = { Text("This scanned page will be permanently removed from this document.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        if (target != null) {
                            scope.launch {
                                val others = pages.filter { it.id != target.id }
                                container.repository.deletePage(target)
                                if (others.isNotEmpty()) {
                                    val fallback = others.getOrNull(currentIndex.coerceAtMost(others.lastIndex)) ?: others.first()
                                    currentPageId = fallback.id
                                } else {
                                    container.repository.deleteDocument(docId)
                                    onDocumentEmpty()
                                }
                            }
                        }
                    },
                ) {
                    Text("Delete", color = BlurRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EditorDockItem(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val activeColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        selected -> SharpGreen
        tint != null -> tint
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = activeColor, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = activeColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
