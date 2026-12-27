package me.kamrulislam.skanner.ui.crop

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.cv.AspectPreset
import me.kamrulislam.skanner.cv.DocumentQuadDetector
import me.kamrulislam.skanner.cv.ExifBitmapLoader
import me.kamrulislam.skanner.cv.NormPoint
import me.kamrulislam.skanner.cv.NormalizedQuad
import me.kamrulislam.skanner.ui.theme.SharpGreen
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DragHandle { TL, TR, BR, BL, TOP, RIGHT, BOTTOM, LEFT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropCornerScreen(
    container: AppContainer,
    docId: Long,
    pageId: Long,
    isIdCardPreset: Boolean = false,
    fromCamera: Boolean = false,
    isReCropFromEditor: Boolean = false,
    confirmLabel: String = "Next",
    onBack: () -> Unit,
    onRetake: (() -> Unit)? = null,
    onConfirmed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val quadState = remember { mutableStateOf(NormalizedQuad.DEFAULT_INSET) }
    var quad by quadState
    var rotationSteps by remember { mutableIntStateOf(0) }
    var preset by remember(isIdCardPreset) {
        mutableStateOf(if (isIdCardPreset) AspectPreset.ID_CARD else AspectPreset.AUTO_TRUE)
    }
    var isSaving by remember { mutableStateOf(false) }
    var activeHandle by remember { mutableStateOf<DragHandle?>(null) }
    var activePoint by remember { mutableStateOf<NormPoint?>(null) }

    fun confirmAndStraighten() {
        if (isSaving || previewBitmap == null) return
        scope.launch {
            isSaving = true
            runCatching {
                container.repository.recropAndWarpPage(pageId, quad, rotationSteps, preset)
            }.onSuccess {
                isSaving = false
                onConfirmed()
            }.onFailure { err ->
                isSaving = false
                Toast.makeText(context, "Warp failed: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(pageId) {
        val page = container.repository.getPage(pageId) ?: return@LaunchedEffect
        quad = NormalizedQuad.fromJson(page.cropPointsJson)
        val bmp = withContext(Dispatchers.IO) {
            ExifBitmapLoader.loadUprightBitmap(File(page.rawPath), maxLongEdge = 1600)
        }
        previewBitmap = bmp
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isReCropFromEditor) "Adjust Crop" else "Crop & Straighten") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (fromCamera && onRetake != null) {
                        TextButton(
                            enabled = !isSaving,
                            onClick = onRetake,
                        ) {
                            Text("Retake")
                        }
                    }
                    TextButton(
                        enabled = !isSaving && previewBitmap != null,
                        onClick = { confirmAndStraighten() },
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Text(confirmLabel, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(2.dp))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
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
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Aspect ratio preset chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    AspectPreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(p.label) },
                        )
                    }
                }
                // CamScanner thumb-zone bottom bar: Left | Right | Auto | All | Next ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CropToolItem(
                        icon = Icons.AutoMirrored.Rounded.RotateLeft,
                        label = "Left",
                        enabled = !isSaving && previewBitmap != null,
                        onClick = {
                            val bmp = previewBitmap ?: return@CropToolItem
                            previewBitmap = ExifBitmapLoader.rotateBitmap270(bmp)
                            quad = quad.rotate90CounterClockwise()
                            rotationSteps = (rotationSteps + 3) % 4
                        },
                    )
                    CropToolItem(
                        icon = Icons.AutoMirrored.Rounded.RotateRight,
                        label = "Right",
                        enabled = !isSaving && previewBitmap != null,
                        onClick = {
                            val bmp = previewBitmap ?: return@CropToolItem
                            previewBitmap = ExifBitmapLoader.rotateBitmap90(bmp)
                            quad = quad.rotate90Clockwise()
                            rotationSteps = (rotationSteps + 1) % 4
                        },
                    )
                    CropToolItem(
                        icon = Icons.Rounded.AutoFixHigh,
                        label = "Auto",
                        enabled = !isSaving && previewBitmap != null,
                        onClick = {
                            val bmp = previewBitmap ?: return@CropToolItem
                            scope.launch {
                                val detected = withContext(Dispatchers.Default) {
                                    DocumentQuadDetector.detectFromBitmap(bmp)
                                }
                                if (detected != null) {
                                    quad = detected
                                } else {
                                    Toast.makeText(context, "No clear border found", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                    CropToolItem(
                        icon = Icons.Rounded.Fullscreen,
                        label = "All",
                        enabled = !isSaving && previewBitmap != null,
                        onClick = { quad = NormalizedQuad.FULL },
                    )
                    Button(
                        enabled = !isSaving && previewBitmap != null,
                        onClick = { confirmAndStraighten() },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Text(confirmLabel, maxLines = 1)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
    ) { padding ->
        val bmp = previewBitmap
        if (bmp == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
        val density = LocalDensity.current
        val cornerHitRadiusPx = remember(density) { with(density) { 52.dp.toPx() } }
        val edgeHitRadiusPx = remember(density) { with(density) { 58.dp.toPx() } }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF101314))
                .padding(18.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(bmp) {
                        fun imgRect(): Rect {
                            val s = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                            val w = bmp.width * s
                            val h = bmp.height * s
                            val left = (size.width - w) * 0.5f
                            val top = (size.height - h) * 0.5f
                            return Rect(left, top, left + w, top + h)
                        }

                        fun toScreen(p: NormPoint, r: Rect) = Offset(r.left + p.x * r.width, r.top + p.y * r.height)

                        fun handlePoint(q: NormalizedQuad, h: DragHandle): NormPoint = when (h) {
                            DragHandle.TL -> q.topLeft
                            DragHandle.TR -> q.topRight
                            DragHandle.BR -> q.bottomRight
                            DragHandle.BL -> q.bottomLeft
                            DragHandle.TOP -> NormPoint((q.topLeft.x + q.topRight.x) * 0.5f, (q.topLeft.y + q.topRight.y) * 0.5f)
                            DragHandle.BOTTOM -> NormPoint((q.bottomLeft.x + q.bottomRight.x) * 0.5f, (q.bottomLeft.y + q.bottomRight.y) * 0.5f)
                            DragHandle.LEFT -> NormPoint((q.topLeft.x + q.bottomLeft.x) * 0.5f, (q.topLeft.y + q.bottomLeft.y) * 0.5f)
                            DragHandle.RIGHT -> NormPoint((q.topRight.x + q.bottomRight.x) * 0.5f, (q.topRight.y + q.bottomRight.y) * 0.5f)
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val r0 = imgRect()
                            val startQuad = quadState.value
                            val startPos = down.position

                            val corners = listOf(
                                DragHandle.TL to toScreen(startQuad.topLeft, r0),
                                DragHandle.TR to toScreen(startQuad.topRight, r0),
                                DragHandle.BR to toScreen(startQuad.bottomRight, r0),
                                DragHandle.BL to toScreen(startQuad.bottomLeft, r0),
                            )
                            val midpoints = listOf(
                                DragHandle.TOP to toScreen(handlePoint(startQuad, DragHandle.TOP), r0),
                                DragHandle.RIGHT to toScreen(handlePoint(startQuad, DragHandle.RIGHT), r0),
                                DragHandle.BOTTOM to toScreen(handlePoint(startQuad, DragHandle.BOTTOM), r0),
                                DragHandle.LEFT to toScreen(handlePoint(startQuad, DragHandle.LEFT), r0),
                            )

                            val nearestCorner = corners.minByOrNull { hypot(it.second.x - startPos.x, it.second.y - startPos.y) }
                            val nearestMid = midpoints.minByOrNull { hypot(it.second.x - startPos.x, it.second.y - startPos.y) }

                            val pickedHandle = when {
                                nearestCorner != null && hypot(nearestCorner.second.x - startPos.x, nearestCorner.second.y - startPos.y) <= cornerHitRadiusPx ->
                                    nearestCorner.first
                                nearestMid != null && hypot(nearestMid.second.x - startPos.x, nearestMid.second.y - startPos.y) <= edgeHitRadiusPx ->
                                    nearestMid.first
                                else -> null
                            } ?: return@awaitEachGesture

                            down.consume()
                            activeHandle = pickedHandle
                            activePoint = handlePoint(startQuad, pickedHandle)

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    change.consume()

                                    val r = imgRect()
                                    val dx = (change.position.x - startPos.x) / r.width.coerceAtLeast(1f)
                                    val dy = (change.position.y - startPos.y) / r.height.coerceAtLeast(1f)

                                    val updated = when (pickedHandle) {
                                        DragHandle.TL -> startQuad.copy(
                                            topLeft = NormPoint(startQuad.topLeft.x + dx, startQuad.topLeft.y + dy).clamped(),
                                        )
                                        DragHandle.TR -> startQuad.copy(
                                            topRight = NormPoint(startQuad.topRight.x + dx, startQuad.topRight.y + dy).clamped(),
                                        )
                                        DragHandle.BR -> startQuad.copy(
                                            bottomRight = NormPoint(startQuad.bottomRight.x + dx, startQuad.bottomRight.y + dy).clamped(),
                                        )
                                        DragHandle.BL -> startQuad.copy(
                                            bottomLeft = NormPoint(startQuad.bottomLeft.x + dx, startQuad.bottomLeft.y + dy).clamped(),
                                        )
                                        DragHandle.TOP -> startQuad.copy(
                                            topLeft = NormPoint(startQuad.topLeft.x, startQuad.topLeft.y + dy).clamped(),
                                            topRight = NormPoint(startQuad.topRight.x, startQuad.topRight.y + dy).clamped(),
                                        )
                                        DragHandle.BOTTOM -> startQuad.copy(
                                            bottomLeft = NormPoint(startQuad.bottomLeft.x, startQuad.bottomLeft.y + dy).clamped(),
                                            bottomRight = NormPoint(startQuad.bottomRight.x, startQuad.bottomRight.y + dy).clamped(),
                                        )
                                        DragHandle.LEFT -> startQuad.copy(
                                            topLeft = NormPoint(startQuad.topLeft.x + dx, startQuad.topLeft.y).clamped(),
                                            bottomLeft = NormPoint(startQuad.bottomLeft.x + dx, startQuad.bottomLeft.y).clamped(),
                                        )
                                        DragHandle.RIGHT -> startQuad.copy(
                                            topRight = NormPoint(startQuad.topRight.x + dx, startQuad.topRight.y).clamped(),
                                            bottomRight = NormPoint(startQuad.bottomRight.x + dx, startQuad.bottomRight.y).clamped(),
                                        )
                                    }
                                    quadState.value = updated
                                    activePoint = handlePoint(updated, pickedHandle)
                                }
                            } finally {
                                activeHandle = null
                                activePoint = null
                            }
                        }
                    },
            ) {
                val scale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val left = (size.width - drawW) * 0.5f
                val top = (size.height - drawH) * 0.5f

                drawImage(
                    image = imageBitmap,
                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
                )

                fun pt(p: NormPoint) = Offset(left + p.x * drawW, top + p.y * drawH)
                val tl = pt(quad.topLeft)
                val tr = pt(quad.topRight)
                val br = pt(quad.bottomRight)
                val bl = pt(quad.bottomLeft)

                val polyPath = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(polyPath, color = SharpGreen.copy(alpha = 0.14f))
                drawPath(polyPath, color = SharpGreen, style = Stroke(width = 5f))

                // 4 Corner handles (highlight active handle visually)
                listOf(
                    DragHandle.TL to tl,
                    DragHandle.TR to tr,
                    DragHandle.BR to br,
                    DragHandle.BL to bl,
                ).forEach { (h, c) ->
                    val isActive = activeHandle == h
                    if (isActive) {
                        drawCircle(SharpGreen.copy(alpha = 0.28f), radius = 34f, center = c)
                    }
                    drawCircle(Color.White, radius = if (isActive) 24f else 20f, center = c)
                    drawCircle(SharpGreen, radius = if (isActive) 17f else 14f, center = c)
                }

                // 4 Midpoint edge handles
                listOf(
                    DragHandle.TOP to (tl + tr) * 0.5f,
                    DragHandle.RIGHT to (tr + br) * 0.5f,
                    DragHandle.BOTTOM to (bl + br) * 0.5f,
                    DragHandle.LEFT to (tl + bl) * 0.5f,
                ).forEach { (h, m) ->
                    val isActive = activeHandle == h
                    if (isActive) {
                        drawCircle(SharpGreen.copy(alpha = 0.28f), radius = 26f, center = m)
                    }
                    drawCircle(Color.White, radius = if (isActive) 16f else 12f, center = m)
                    drawCircle(SharpGreen, radius = if (isActive) 11f else 8f, center = m)
                }

                // Circular 2.5x Magnifier Loupe offset above thumb while dragging
                val focusPt = activePoint
                if (focusPt != null) {
                    val loupeRadius = 110f
                    val screenPt = pt(focusPt)
                    val loupeCenterX = if (screenPt.y < loupeRadius * 2.4f && screenPt.x < size.width * 0.5f) {
                        size.width - loupeRadius - 12f
                    } else if (screenPt.y < loupeRadius * 2.4f) {
                        loupeRadius + 12f
                    } else {
                        screenPt.x.coerceIn(loupeRadius + 8f, size.width - loupeRadius - 8f)
                    }
                    val loupeCenterY = if (screenPt.y < loupeRadius * 2.4f) {
                        loupeRadius + 12f
                    } else {
                        (screenPt.y - loupeRadius - 90f).coerceAtLeast(loupeRadius + 8f)
                    }
                    val loupeCenter = Offset(loupeCenterX, loupeCenterY)
                    val srcSampleRadius = (min(bmp.width, bmp.height) * 0.08f).roundToInt().coerceAtLeast(24)
                    val sx = (focusPt.x * bmp.width - srcSampleRadius).roundToInt().coerceIn(0, bmp.width - 1)
                    val sy = (focusPt.y * bmp.height - srcSampleRadius).roundToInt().coerceIn(0, bmp.height - 1)
                    val sw = (srcSampleRadius * 2).coerceAtMost(bmp.width - sx)
                    val sh = (srcSampleRadius * 2).coerceAtMost(bmp.height - sy)

                    val clip = Path().apply {
                        addOval(Rect(loupeCenter.x - loupeRadius, loupeCenter.y - loupeRadius, loupeCenter.x + loupeRadius, loupeCenter.y + loupeRadius))
                    }
                    clipPath(clip) {
                        drawImage(
                            image = imageBitmap,
                            srcOffset = IntOffset(sx, sy),
                            srcSize = IntSize(sw, sh),
                            dstOffset = IntOffset((loupeCenter.x - loupeRadius).roundToInt(), (loupeCenter.y - loupeRadius).roundToInt()),
                            dstSize = IntSize((loupeRadius * 2).roundToInt(), (loupeRadius * 2).roundToInt()),
                        )
                        // Crosshair
                        drawLine(SharpGreen, Offset(loupeCenter.x - 20f, loupeCenter.y), Offset(loupeCenter.x + 20f, loupeCenter.y), strokeWidth = 3f)
                        drawLine(SharpGreen, Offset(loupeCenter.x, loupeCenter.y - 20f), Offset(loupeCenter.x, loupeCenter.y + 20f), strokeWidth = 3f)
                    }
                    drawCircle(Color.White, radius = loupeRadius, center = loupeCenter, style = Stroke(width = 6f))
                }
            }
        }
    }
}

@Composable
private fun CropToolItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
