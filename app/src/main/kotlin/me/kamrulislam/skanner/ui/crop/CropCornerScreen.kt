package me.kamrulislam.skanner.ui.crop

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
    onBack: () -> Unit,
    onConfirmed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(NormalizedQuad.DEFAULT_INSET) }
    var rotationSteps by remember { mutableIntStateOf(0) }
    var preset by remember { mutableStateOf(AspectPreset.AUTO_TRUE) }
    var isSaving by remember { mutableStateOf(false) }
    var activeHandle by remember { mutableStateOf<DragHandle?>(null) }
    var activePoint by remember { mutableStateOf<NormPoint?>(null) }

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
                title = { Text("Adjust Corners") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    Button(
                        enabled = !isSaving && previewBitmap != null,
                        onClick = {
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
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Confirm")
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
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = {
                        val bmp = previewBitmap ?: return@TextButton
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
                    }) {
                        Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Auto")
                    }
                    TextButton(onClick = { quad = NormalizedQuad.FULL }) {
                        Icon(Icons.Rounded.Fullscreen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Full")
                    }
                    TextButton(onClick = {
                        val bmp = previewBitmap ?: return@TextButton
                        previewBitmap = ExifBitmapLoader.rotateBitmap90(bmp)
                        quad = quad.rotate90Clockwise()
                        rotationSteps = (rotationSteps + 1) % 4
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate 90°")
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
                    .pointerInput(bmp, quad) {
                        fun imgRect(): Rect {
                            val s = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                            val w = bmp.width * s
                            val h = bmp.height * s
                            val left = (size.width - w) * 0.5f
                            val top = (size.height - h) * 0.5f
                            return Rect(left, top, left + w, top + h)
                        }

                        fun toScreen(p: NormPoint, r: Rect) = Offset(r.left + p.x * r.width, r.top + p.y * r.height)
                        fun toNorm(o: Offset, r: Rect) = NormPoint(
                            ((o.x - r.left) / r.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                            ((o.y - r.top) / r.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
                        )

                        detectDragGestures(
                            onDragStart = { start ->
                                val r = imgRect()
                                val tl = toScreen(quad.topLeft, r)
                                val tr = toScreen(quad.topRight, r)
                                val br = toScreen(quad.bottomRight, r)
                                val bl = toScreen(quad.bottomLeft, r)
                                val midTop = (tl + tr) * 0.5f
                                val midRight = (tr + br) * 0.5f
                                val midBot = (bl + br) * 0.5f
                                val midLeft = (tl + bl) * 0.5f

                                val candidates = listOf(
                                    DragHandle.TL to tl,
                                    DragHandle.TR to tr,
                                    DragHandle.BR to br,
                                    DragHandle.BL to bl,
                                    DragHandle.TOP to midTop,
                                    DragHandle.RIGHT to midRight,
                                    DragHandle.BOTTOM to midBot,
                                    DragHandle.LEFT to midLeft,
                                )
                                val nearest = candidates.minByOrNull { hypot(it.second.x - start.x, it.second.y - start.y) }
                                if (nearest != null && hypot(nearest.second.x - start.x, nearest.second.y - start.y) < 110f) {
                                    activeHandle = nearest.first
                                    activePoint = toNorm(nearest.second, r)
                                }
                            },
                            onDragEnd = {
                                activeHandle = null
                                activePoint = null
                            },
                            onDragCancel = {
                                activeHandle = null
                                activePoint = null
                            },
                            onDrag = { change, dragAmount ->
                                val handle = activeHandle ?: return@detectDragGestures
                                change.consume()
                                val r = imgRect()
                                val dx = dragAmount.x / r.width.coerceAtLeast(1f)
                                val dy = dragAmount.y / r.height.coerceAtLeast(1f)

                                quad = when (handle) {
                                    DragHandle.TL -> quad.copy(topLeft = NormPoint(quad.topLeft.x + dx, quad.topLeft.y + dy).clamped())
                                    DragHandle.TR -> quad.copy(topRight = NormPoint(quad.topRight.x + dx, quad.topRight.y + dy).clamped())
                                    DragHandle.BR -> quad.copy(bottomRight = NormPoint(quad.bottomRight.x + dx, quad.bottomRight.y + dy).clamped())
                                    DragHandle.BL -> quad.copy(bottomLeft = NormPoint(quad.bottomLeft.x + dx, quad.bottomLeft.y + dy).clamped())
                                    DragHandle.TOP -> quad.copy(
                                        topLeft = NormPoint(quad.topLeft.x, quad.topLeft.y + dy).clamped(),
                                        topRight = NormPoint(quad.topRight.x, quad.topRight.y + dy).clamped(),
                                    )
                                    DragHandle.BOTTOM -> quad.copy(
                                        bottomLeft = NormPoint(quad.bottomLeft.x, quad.bottomLeft.y + dy).clamped(),
                                        bottomRight = NormPoint(quad.bottomRight.x, quad.bottomRight.y + dy).clamped(),
                                    )
                                    DragHandle.LEFT -> quad.copy(
                                        topLeft = NormPoint(quad.topLeft.x + dx, quad.topLeft.y).clamped(),
                                        bottomLeft = NormPoint(quad.bottomLeft.x + dx, quad.bottomLeft.y).clamped(),
                                    )
                                    DragHandle.RIGHT -> quad.copy(
                                        topRight = NormPoint(quad.topRight.x + dx, quad.topRight.y).clamped(),
                                        bottomRight = NormPoint(quad.bottomRight.x + dx, quad.bottomRight.y).clamped(),
                                    )
                                }
                                activePoint = when (handle) {
                                    DragHandle.TL -> quad.topLeft
                                    DragHandle.TR -> quad.topRight
                                    DragHandle.BR -> quad.bottomRight
                                    DragHandle.BL -> quad.bottomLeft
                                    DragHandle.TOP -> NormPoint((quad.topLeft.x + quad.topRight.x) * 0.5f, (quad.topLeft.y + quad.topRight.y) * 0.5f)
                                    DragHandle.BOTTOM -> NormPoint((quad.bottomLeft.x + quad.bottomRight.x) * 0.5f, (quad.bottomLeft.y + quad.bottomRight.y) * 0.5f)
                                    DragHandle.LEFT -> NormPoint((quad.topLeft.x + quad.bottomLeft.x) * 0.5f, (quad.topLeft.y + quad.bottomLeft.y) * 0.5f)
                                    DragHandle.RIGHT -> NormPoint((quad.topRight.x + quad.bottomRight.x) * 0.5f, (quad.topRight.y + quad.bottomRight.y) * 0.5f)
                                }
                            },
                        )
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

                // 4 Corner handles
                listOf(tl, tr, br, bl).forEach { c ->
                    drawCircle(Color.White, radius = 20f, center = c)
                    drawCircle(SharpGreen, radius = 14f, center = c)
                }

                // 4 Midpoint edge handles
                listOf((tl + tr) * 0.5f, (tr + br) * 0.5f, (bl + br) * 0.5f, (tl + bl) * 0.5f).forEach { m ->
                    drawCircle(Color.White, radius = 12f, center = m)
                    drawCircle(SharpGreen, radius = 8f, center = m)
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
