package me.kamrulislam.skanner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.launch
import me.kamrulislam.skanner.ui.crop.CropCornerScreen
import me.kamrulislam.skanner.ui.detail.DocumentDetailScreen
import me.kamrulislam.skanner.ui.enhance.EnhanceScreen
import me.kamrulislam.skanner.ui.home.HomeScreen
import me.kamrulislam.skanner.ui.scan.ScanMode
import me.kamrulislam.skanner.ui.scan.ScanScreen
import me.kamrulislam.skanner.ui.settings.SettingsScreen

@Composable
fun MainNavigation(container: AppContainer) {
    val backStack = rememberNavBackStack(HomeRoute)
    val scope = rememberCoroutineScope()

    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(
                    container = container,
                    onScanClick = { backStack.add(ScanRoute(existingDocId = -1L, isIdCardMode = false)) },
                    onIdCardClick = { backStack.add(ScanRoute(existingDocId = -1L, isIdCardMode = true)) },
                    onOpenDocument = { docId -> backStack.add(DetailRoute(docId)) },
                    onOpenNewSingleImport = { docId, pageId ->
                        backStack.add(DetailRoute(docId))
                        backStack.add(
                            CropRoute(
                                docId = docId,
                                pageId = pageId,
                                isIdCardPreset = false,
                                fromCamera = false,
                                isReCropFromEditor = false,
                                continuationAfterCrop = EnhanceContinuation.SINGLE_CAPTURE,
                            ),
                        )
                    },
                    onOpenNewMultiImport = { docId, firstPageId ->
                        backStack.add(DetailRoute(docId))
                        backStack.add(
                            EnhanceRoute(
                                docId = docId,
                                pageId = firstPageId,
                                fromCamera = false,
                                continuation = EnhanceContinuation.EDIT_EXISTING,
                            ),
                        )
                    },
                    onSettingsClick = { backStack.add(SettingsRoute) },
                )
            }
            entry<ScanRoute> { key ->
                ScanScreen(
                    container = container,
                    existingDocId = key.existingDocId.takeIf { it > 0L },
                    initialIdCardMode = key.isIdCardMode,
                    initialModeName = key.initialModeName,
                    onBack = { backStack.removeLastOrNull() },
                    onPageCaptured = { docId, pageId, mode, newPageCount ->
                        // Persist docId and ScanMode on ScanRoute so returning from Enhance/Crop keeps session state
                        val scanIdx = backStack.indexOfLast { it is ScanRoute }
                        if (scanIdx >= 0) {
                            backStack[scanIdx] = ScanRoute(
                                existingDocId = docId,
                                isIdCardMode = mode == ScanMode.ID_CARD,
                                initialModeName = mode.name,
                            )
                        }
                        val continuation = when (mode) {
                            ScanMode.SINGLE -> EnhanceContinuation.SINGLE_CAPTURE
                            ScanMode.BATCH -> EnhanceContinuation.BATCH_CAPTURE
                            ScanMode.ID_CARD -> if (newPageCount <= 1) {
                                EnhanceContinuation.ID_CARD_FRONT_CAPTURE
                            } else {
                                EnhanceContinuation.SINGLE_CAPTURE
                            }
                        }
                        // CamScanner flow: ALWAYS open Crop -> Next -> Straightened Enhance Preview before closing!
                        backStack.add(
                            CropRoute(
                                docId = docId,
                                pageId = pageId,
                                isIdCardPreset = mode == ScanMode.ID_CARD,
                                fromCamera = true,
                                isReCropFromEditor = false,
                                continuationAfterCrop = continuation,
                            ),
                        )
                    },
                    onFinishBatch = { docId ->
                        if (backStack.lastOrNull() is ScanRoute) {
                            backStack.removeLastOrNull()
                        }
                        if (backStack.lastOrNull() !is DetailRoute) {
                            backStack.add(DetailRoute(docId))
                        }
                    },
                )
            }
            entry<CropRoute> { key ->
                CropCornerScreen(
                    container = container,
                    docId = key.docId,
                    pageId = key.pageId,
                    isIdCardPreset = key.isIdCardPreset,
                    fromCamera = key.fromCamera,
                    isReCropFromEditor = key.isReCropFromEditor,
                    confirmLabel = if (key.isReCropFromEditor) "Apply" else "Next",
                    onBack = { backStack.removeLastOrNull() },
                    onRetake = if (key.fromCamera) {
                        {
                            scope.launch {
                                val page = container.repository.getPage(key.pageId)
                                if (page != null) container.repository.deletePage(page)
                            }
                            backStack.removeLastOrNull()
                        }
                    } else null,
                    onConfirmed = {
                        if (key.isReCropFromEditor) {
                            // Return directly to the open EnhanceRoute showing the newly straightened scan
                            backStack.removeLastOrNull()
                        } else {
                            // Keep CropRoute underneath EnhanceRoute so Back/Crop restores corners intact
                            backStack.add(
                                EnhanceRoute(
                                    docId = key.docId,
                                    pageId = key.pageId,
                                    fromCamera = key.fromCamera,
                                    continuation = key.continuationAfterCrop,
                                ),
                            )
                        }
                    },
                )
            }
            entry<EnhanceRoute> { key ->
                EnhanceScreen(
                    container = container,
                    docId = key.docId,
                    pageId = key.pageId,
                    continuation = key.continuation,
                    onBack = { backStack.removeLastOrNull() },
                    onCropCurrentPage = { currentPageId, isIdCard ->
                        val prevCrop = if (backStack.size >= 2) {
                            backStack[backStack.lastIndex - 1] as? CropRoute
                        } else null
                        if (prevCrop != null && prevCrop.pageId == currentPageId) {
                            backStack.removeLastOrNull()
                        } else {
                            backStack.add(
                                CropRoute(
                                    docId = key.docId,
                                    pageId = currentPageId,
                                    isIdCardPreset = isIdCard,
                                    fromCamera = false,
                                    isReCropFromEditor = true,
                                ),
                            )
                        }
                    },
                    onRetake = if (key.fromCamera) {
                        {
                            scope.launch {
                                val page = container.repository.getPage(key.pageId)
                                if (page != null) container.repository.deletePage(page)
                            }
                            backStack.removeLastOrNull() // pop EnhanceRoute
                            if (backStack.lastOrNull() is CropRoute) {
                                backStack.removeLastOrNull() // pop CropRoute -> back to ScanRoute
                            }
                        }
                    } else null,
                    onContinueNextCapture = if (
                        key.continuation == EnhanceContinuation.BATCH_CAPTURE ||
                        key.continuation == EnhanceContinuation.ID_CARD_FRONT_CAPTURE
                    ) {
                        {
                            backStack.removeLastOrNull() // pop EnhanceRoute
                            if (backStack.lastOrNull() is CropRoute) {
                                backStack.removeLastOrNull() // pop CropRoute -> back to ScanRoute
                            }
                        }
                    } else null,
                    onDocumentEmpty = {
                        backStack.removeLastOrNull()
                        while (backStack.lastOrNull() is CropRoute || backStack.lastOrNull() is ScanRoute) {
                            backStack.removeLastOrNull()
                        }
                        if (backStack.lastOrNull() is DetailRoute) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onDone = {
                        backStack.removeLastOrNull() // pop EnhanceRoute
                        while (backStack.lastOrNull() is CropRoute || backStack.lastOrNull() is ScanRoute) {
                            backStack.removeLastOrNull()
                        }
                        if (backStack.lastOrNull() !is DetailRoute) {
                            backStack.add(DetailRoute(key.docId))
                        }
                    },
                )
            }
            entry<DetailRoute> { key ->
                DocumentDetailScreen(
                    container = container,
                    docId = key.docId,
                    onBack = { backStack.removeLastOrNull() },
                    onAddPagesViaCamera = { isId ->
                        backStack.add(
                            ScanRoute(
                                existingDocId = key.docId,
                                isIdCardMode = isId,
                                initialModeName = if (isId) ScanMode.ID_CARD.name else ScanMode.BATCH.name,
                            ),
                        )
                    },
                    onEnhancePage = { pageId ->
                        backStack.add(
                            EnhanceRoute(
                                docId = key.docId,
                                pageId = pageId,
                                fromCamera = false,
                                continuation = EnhanceContinuation.EDIT_EXISTING,
                            ),
                        )
                    },
                    onImportedSinglePage = { pageId ->
                        backStack.add(
                            CropRoute(
                                docId = key.docId,
                                pageId = pageId,
                                isIdCardPreset = false,
                                fromCamera = false,
                                isReCropFromEditor = false,
                                continuationAfterCrop = EnhanceContinuation.SINGLE_CAPTURE,
                            ),
                        )
                    },
                    onImportedMultiplePages = { firstPageId ->
                        backStack.add(
                            EnhanceRoute(
                                docId = key.docId,
                                pageId = firstPageId,
                                fromCamera = false,
                                continuation = EnhanceContinuation.EDIT_EXISTING,
                            ),
                        )
                    },
                )
            }
            entry<SettingsRoute> {
                SettingsScreen(
                    container = container,
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        },
    )
}
