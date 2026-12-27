package me.kamrulislam.skanner.ui.enhance

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.cv.DocumentFilters
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.cv.FilterSettings
import me.kamrulislam.skanner.cv.FilterType
import me.kamrulislam.skanner.ui.theme.SharpGreen
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhanceScreen(
    container: AppContainer,
    docId: Long,
    pageId: Long,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var basePreview by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var thumbnails by remember { mutableStateOf<Map<FilterType, Bitmap>>(emptyMap()) }
    var settings by remember { mutableStateOf(FilterSettings()) }
    var showSliders by remember { mutableStateOf(false) }
    var applyToAll by remember { mutableStateOf(false) }
    var holdingOriginal by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isRunningOcr by remember { mutableStateOf(false) }
    var ocrDialogText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pageId) {
        val page = container.repository.getPage(pageId) ?: return@LaunchedEffect
        val loadedFilter = runCatching { FilterType.valueOf(page.filterType) }.getOrDefault(FilterType.MAGIC_COLOR)
        settings = FilterSettings(loadedFilter, page.brightness, page.contrast, page.sharpness)

        val preview = withContext(Dispatchers.IO) {
            ExifBitmapLoader.loadUprightBitmap(File(page.warpedPath), maxLongEdge = 1100)
        }
        basePreview = preview

        // Generate preset thumbnails quickly in background
        val thumbSource = ExifBitmapLoader.downscaleForPreview(preview, 180)
        val generated = withContext(Dispatchers.Default) {
            FilterType.entries.associateWith { f ->
                DocumentFilters.apply(thumbSource, FilterSettings(filterType = f))
            }
        }
        thumbnails = generated
    }

    // Re-render live preview smoothly whenever filter or sliders change
    LaunchedEffect(basePreview, settings) {
        val src = basePreview ?: return@LaunchedEffect
        delay(45)
        renderedPreview = withContext(Dispatchers.Default) {
            runCatching { DocumentFilters.apply(src, settings) }.getOrElse { src }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Enhance Scan") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isRunningOcr,
                        onClick = {
                            scope.launch {
                                isRunningOcr = true
                                runCatching {
                                    container.repository.applyFilterToPage(pageId, settings)
                                    container.repository.runOcrOnPage(pageId, autoRenameIfDefault = true)
                                }.onSuccess { text ->
                                    isRunningOcr = false
                                    ocrDialogText = text.ifBlank { "No text detected on this page." }
                                }.onFailure { err ->
                                    isRunningOcr = false
                                    Toast.makeText(context, "OCR error: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        if (isRunningOcr) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Icon(Icons.Rounded.TextFields, "Extract OCR Text")
                    }

                    Button(
                        enabled = !isSaving && basePreview != null,
                        onClick = {
                            scope.launch {
                                isSaving = true
                                runCatching {
                                    if (applyToAll) {
                                        container.repository.applyFilterToAllPages(docId, settings)
                                    } else {
                                        container.repository.applyFilterToPage(pageId, settings)
                                    }
                                    // Background OCR extraction so PDF search works immediately
                                    container.repository.runOcrOnPage(pageId, autoRenameIfDefault = true)
                                }.onSuccess {
                                    isSaving = false
                                    onDone()
                                }.onFailure { err ->
                                    isSaving = false
                                    Toast.makeText(context, "Save failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (isSaving) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        else Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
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
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showSliders) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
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

                // Filter carousel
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
                                    .size(width = 64.dp, height = 80.dp)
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
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = filter.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) SharpGreen else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showSliders = !showSliders }) {
                        Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (showSliders) "Hide Sliders" else "Fine-Tune")
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.pointerInput(Unit) {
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
                            Icon(Icons.Rounded.Compare, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (holdingOriginal) "Showing Original" else "Hold: Original", style = MaterialTheme.typography.labelSmall)
                        }
                    }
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
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    ocrDialogText?.let { text ->
        AlertDialog(
            onDismissRequest = { ocrDialogText = null },
            title = { Text("Extracted OCR Text") },
            text = {
                Text(
                    text = text,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("sKanner OCR", text))
                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                    ocrDialogText = null
                }) { Text("Copy Text") }
            },
            dismissButton = {
                TextButton(onClick = { ocrDialogText = null }) { Text("Close") }
            },
        )
    }
}
