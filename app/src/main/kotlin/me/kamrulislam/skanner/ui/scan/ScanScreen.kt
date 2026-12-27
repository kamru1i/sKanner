package me.kamrulislam.skanner.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.camera.DocumentFrameAnalyzer
import me.kamrulislam.skanner.camera.FrameAnalysisState
import me.kamrulislam.skanner.camera.ScanSurfaceMode
import me.kamrulislam.skanner.camera.TiltLevelMonitor
import me.kamrulislam.skanner.camera.TiltState
import me.kamrulislam.skanner.cv.AspectPreset
import me.kamrulislam.skanner.cv.BlurStatus
import me.kamrulislam.skanner.ui.theme.BlurRed
import me.kamrulislam.skanner.ui.theme.SharpGreen
import me.kamrulislam.skanner.ui.theme.WarnAmber
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class ScanMode(val label: String) {
    SINGLE("Single"),
    BATCH("Batch"),
    ID_CARD("ID Card"),
}

@Composable
fun ScanScreen(
    container: AppContainer,
    existingDocId: Long?,
    initialIdCardMode: Boolean,
    initialModeName: String = "",
    onBack: () -> Unit,
    onPageCaptured: (docId: Long, pageId: Long, mode: ScanMode, newPageCount: Int) -> Unit,
    onFinishBatch: (docId: Long) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (!hasPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "Camera Access Needed",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "sKanner uses your camera strictly on-device for flat-field sharp document scanning. Zero uploads, zero ads.",
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Grant Camera Permission")
                }
                Text(
                    "Back",
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.clickable(onClick = onBack).padding(8.dp),
                )
            }
        }
        return
    }

    val tiltMonitor = remember(context) { TiltLevelMonitor(context) }
    val tiltState by remember { tiltMonitor.observeTilt(levelThresholdDeg = 4.5f) }
        .collectAsState(initial = TiltState())

    var modeName by rememberSaveable(initialIdCardMode, existingDocId, initialModeName) {
        mutableStateOf(
            when {
                initialModeName.isNotBlank() -> initialModeName
                initialIdCardMode -> ScanMode.ID_CARD.name
                existingDocId != null -> ScanMode.BATCH.name
                else -> ScanMode.SINGLE.name
            },
        )
    }
    val mode = runCatching { ScanMode.valueOf(modeName) }.getOrDefault(ScanMode.SINGLE)
    var activeDocId by rememberSaveable(existingDocId) { mutableLongStateOf(existingDocId ?: -1L) }

    val docPages by remember(activeDocId) {
        if (activeDocId > 0L) container.repository.observePages(activeDocId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val batchCount = docPages.size
    val idCardSide = if (batchCount == 0) 0 else 1 // 0 = Front, 1 = Back

    var selectedZoom by remember { mutableFloatStateOf(1.5f) } // Flat-field smart default
    var torchEnabled by remember { mutableStateOf(false) }
    var flatModeEnabled by remember { mutableStateOf(true) }
    var autoCaptureEnabled by remember { mutableStateOf(false) }
    var showExposureSlider by remember { mutableStateOf(false) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var minExposure by remember { mutableIntStateOf(0) }
    var maxExposure by remember { mutableIntStateOf(0) }

    var isCapturing by remember { mutableStateOf(false) }
    var lastAutoSnapMs by remember { mutableLongStateOf(0L) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }

    var analysis by remember { mutableStateOf(FrameAnalysisState()) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember {
        DocumentFrameAnalyzer(minIntervalMs = 120L) { state ->
            analysis = state
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
        }
    }

    // Bind CameraX with 1.5x default flat-field smart zoom
    LaunchedEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                runCatching {
                    val provider = future.get()
                    provider.unbindAll()

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(analysisExecutor, analyzer) }

                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture,
                        imageAnalysis,
                    )
                    boundCamera = camera
                    imageCaptureRef = capture

                    val zoomState = camera.cameraInfo.zoomState.value
                    val minZ = zoomState?.minZoomRatio ?: 1.0f
                    val maxZ = zoomState?.maxZoomRatio ?: 4.0f
                    val safeDefault = 1.5f.coerceIn(minZ, maxZ)
                    selectedZoom = safeDefault
                    camera.cameraControl.setZoomRatio(safeDefault)

                    val expRange = camera.cameraInfo.exposureState.exposureCompensationRange
                    minExposure = expRange.lower
                    maxExposure = expRange.upper
                    exposureIndex = camera.cameraInfo.exposureState.exposureCompensationIndex
                }.onFailure { err ->
                    Toast.makeText(context, "Camera error: ${err.message}", Toast.LENGTH_LONG).show()
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    // Clear focus ring after 1.1s
    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(1100)
            focusTapOffset = null
        }
    }

    fun triggerCapture() {
        val capture = imageCaptureRef ?: return
        if (isCapturing) return
        isCapturing = true

        val tempFile = container.storage.createTempCaptureFile()
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        val liveQuad = analysis.detectedQuad
        val cornerRatio = analysis.sharpness?.cornerRatio ?: 1.0

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        runCatching {
                            val docId = if (activeDocId > 0L) {
                                activeDocId
                            } else {
                                container.repository.createDocument(
                                    isIdCardMode = mode == ScanMode.ID_CARD,
                                ).also { activeDocId = it }
                            }

                            val preset = if (mode == ScanMode.ID_CARD) AspectPreset.ID_CARD else AspectPreset.AUTO_TRUE
                            val page = container.repository.addPageFromCaptureFile(
                                docId = docId,
                                tempFile = tempFile,
                                liveQuadHint = liveQuad,
                                cornerRatioHint = cornerRatio,
                                preset = preset,
                                autoWarpNow = true,
                            )
                            val newCount = container.repository.getPages(docId).size
                            Triple(docId, page.id, newCount)
                        }.onSuccess { (docId, pageId, newCount) ->
                            isCapturing = false
                            analyzer.resetStability()
                            // Immediately open 4-corner resize/crop screen for Single, Batch, AND ID Card modes!
                            onPageCaptured(docId, pageId, mode, newCount)
                        }.onFailure { err ->
                            isCapturing = false
                            Toast.makeText(context, "Capture save failed: ${err.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                    Toast.makeText(context, "Shutter error: ${exception.message}", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    // Auto-capture trigger when quad stable + sharp + adaptive table/wall level satisfied
    LaunchedEffect(analysis, tiltState, autoCaptureEnabled, flatModeEnabled, isCapturing) {
        if (!autoCaptureEnabled || isCapturing) return@LaunchedEffect
        val sharpOk = analysis.sharpness?.isSharpAndReady == true
        val levelOk = !flatModeEnabled || !tiltState.hasSensor || tiltState.isLevel
        val now = SystemClock.elapsedRealtime()
        if (analysis.isQuadStable && sharpOk && levelOk && now - lastAutoSnapMs > 2200L) {
            lastAutoSnapMs = now
            triggerCapture()
        }
    }

    val blurStatus = analysis.sharpness?.status ?: BlurStatus.HOLD_STEADY
    val statusColor by animateColorAsState(
        targetValue = when (blurStatus) {
            BlurStatus.SHARP_AND_READY -> SharpGreen
            BlurStatus.STEP_BACK_FOR_SHARP_EDGES -> WarnAmber
            BlurStatus.HOLD_STEADY -> BlurRed
        },
        label = "sharpnessColor",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Camera Preview + tap-to-focus
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(boundCamera) {
                    detectTapGestures { offset ->
                        val cam = boundCamera ?: return@detectTapGestures
                        focusTapOffset = offset
                        val pt = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build()
                        cam.cameraControl.startFocusAndMetering(action)
                    }
                },
        )

        // Overlay Canvas: Live green document quad, gyroscope dual-reticle level bubble, tap-to-focus ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val quad = analysis.detectedQuad
            if (quad != null) {
                val path = Path().apply {
                    moveTo(quad.topLeft.x * size.width, quad.topLeft.y * size.height)
                    lineTo(quad.topRight.x * size.width, quad.topRight.y * size.height)
                    lineTo(quad.bottomRight.x * size.width, quad.bottomRight.y * size.height)
                    lineTo(quad.bottomLeft.x * size.width, quad.bottomLeft.y * size.height)
                    close()
                }
                val polyColor = if (analysis.isQuadStable && blurStatus == BlurStatus.SHARP_AND_READY) {
                    SharpGreen
                } else {
                    Color(0xFF53DBC9)
                }
                drawPath(path, color = polyColor.copy(alpha = 0.16f))
                drawPath(path, color = polyColor, style = Stroke(width = 6f, cap = StrokeCap.Round))
                listOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft).forEach { p ->
                    drawCircle(polyColor, radius = 14f, center = Offset(p.x * size.width, p.y * size.height))
                }
            }

            // Adaptive level guide: flat table bubble OR upright wall horizon spirit-level
            if (flatModeEnabled && tiltState.hasSensor) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.48f
                if (tiltState.surfaceMode == ScanSurfaceMode.TABLE) {
                    val reticleColor = if (tiltState.isLevel) SharpGreen else Color.White.copy(alpha = 0.7f)
                    drawCircle(reticleColor.copy(alpha = 0.85f), radius = 32f, center = Offset(cx, cy), style = Stroke(3f))
                    val maxOffsetPx = 56f
                    val bx = (tiltState.rollDeg / 20f).coerceIn(-1f, 1f) * maxOffsetPx
                    val by = (tiltState.pitchDeg / 20f).coerceIn(-1f, 1f) * maxOffsetPx
                    drawCircle(reticleColor, radius = 10f, center = Offset(cx + bx, cy + by))
                } else {
                    val guideColor = Color.White.copy(alpha = 0.55f)
                    val barColor = if (tiltState.isLevel) SharpGreen else Color.White.copy(alpha = 0.85f)
                    drawLine(guideColor, Offset(cx - 72f, cy), Offset(cx - 46f, cy), strokeWidth = 3f, cap = StrokeCap.Round)
                    drawLine(guideColor, Offset(cx + 46f, cy), Offset(cx + 72f, cy), strokeWidth = 3f, cap = StrokeCap.Round)
                    drawCircle(barColor.copy(alpha = 0.7f), radius = 10f, center = Offset(cx, cy), style = Stroke(2.5f))
                    val halfLen = 38f
                    val rad = Math.toRadians((-tiltState.wallRollDeg).toDouble())
                    val dx = (cos(rad) * halfLen).toFloat()
                    val dy = (sin(rad) * halfLen).toFloat()
                    drawLine(barColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 5f, cap = StrokeCap.Round)
                }
            }

            // Tap-to-focus ring
            focusTapOffset?.let { tap ->
                drawCircle(Color.Yellow, radius = 44f, center = tap, style = Stroke(3.5f))
            }
        }

        // Top HUD Controls
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = { flatModeEnabled = !flatModeEnabled },
                        modifier = Modifier.background(
                            if (flatModeEnabled) SharpGreen.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.45f),
                            CircleShape,
                        ),
                    ) {
                        Icon(Icons.Rounded.ScreenRotation, "Level Guide", tint = Color.White)
                    }
                    IconButton(
                        onClick = { showExposureSlider = !showExposureSlider },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(Icons.Rounded.Exposure, "Exposure", tint = Color.White)
                    }
                    IconButton(
                        onClick = { autoCaptureEnabled = !autoCaptureEnabled },
                        modifier = Modifier.background(
                            if (autoCaptureEnabled) SharpGreen.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.45f),
                            CircleShape,
                        ),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, "Auto Capture", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            val next = !torchEnabled
                            torchEnabled = next
                            boundCamera?.cameraControl?.enableTorch(next)
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            "Torch",
                            tint = if (torchEnabled) Color.Yellow else Color.White,
                        )
                    }
                }
            }

            // Live 5-Zone Anti-Edge-Blur Status Pill + Auto Table/Wall Orientation Badge
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = statusColor.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    val promptPrefix = if (mode == ScanMode.ID_CARD) {
                        if (idCardSide == 0) "1/2 Front ID · " else "2/2 Back ID · "
                    } else {
                        ""
                    }
                    Text(
                        text = promptPrefix + blurStatus.label,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                if (flatModeEnabled && tiltState.hasSensor) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text(
                            text = "${tiltState.surfaceMode.label} · ${if (tiltState.isLevel) "Level" else "${tiltState.totalTiltDeg.roundToInt()}°"}",
                            color = if (tiltState.isLevel) SharpGreen else Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (torchEnabled) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = "Tip: tilt slightly or turn off flash on glossy IDs to avoid glare.",
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (showExposureSlider && maxExposure > minExposure) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(0.8f),
                ) {
                    Slider(
                        value = exposureIndex.toFloat(),
                        valueRange = minExposure.toFloat()..maxExposure.toFloat(),
                        onValueChange = { v ->
                            val idx = v.roundToInt()
                            exposureIndex = idx
                            boundCamera?.cameraControl?.setExposureCompensationIndex(idx)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }

        // Bottom Controls: Zoom Selector (1.0x | 1.5x | 2.0x), Mode Chips, Shutter & Batch Done
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.52f))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Flat-field Smart Zoom Toggle
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.0f, 1.5f, 2.0f).forEach { z ->
                    val isSelected = kotlin.math.abs(selectedZoom - z) < 0.15f
                    Surface(
                        color = if (isSelected) Color.White else Color.Black.copy(alpha = 0.5f),
                        shape = CircleShape,
                        modifier = Modifier.clickable {
                            val zoomInfo = boundCamera?.cameraInfo?.zoomState?.value
                            val clamped = z.coerceIn(zoomInfo?.minZoomRatio ?: 1.0f, zoomInfo?.maxZoomRatio ?: 4.0f)
                            selectedZoom = clamped
                            boundCamera?.cameraControl?.setZoomRatio(clamped)
                        },
                    ) {
                        Text(
                            text = "${z}x",
                            color = if (isSelected) Color.Black else Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Mode chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScanMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = {
                            modeName = m.name
                        },
                        label = { Text(m.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            labelColor = Color.White,
                        ),
                    )
                }
            }

            // Shutter Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.width(88.dp), contentAlignment = Alignment.Center) {
                    if (autoCaptureEnabled) {
                        Text("AUTO ON", color = SharpGreen, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }

                // Main Shutter Button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) Color.Gray else Color.White)
                        .clickable(enabled = !isCapturing) { triggerCapture() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(strokeWidth = 3.dp, color = Color.Black, modifier = Modifier.size(28.dp))
                    }
                }

                Box(modifier = Modifier.width(88.dp), contentAlignment = Alignment.Center) {
                    if (mode == ScanMode.BATCH && batchCount > 0 && activeDocId > 0L) {
                        Surface(
                            color = SharpGreen,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.clickable { onFinishBatch(activeDocId) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Done ($batchCount)", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
