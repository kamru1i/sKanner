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
                                returnToCameraOnConfirm = false,
                                openEnhanceOnConfirm = true,
                                confirmLabel = "Next",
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
                    onBack = { backStack.removeLastOrNull() },
                    onPageCaptured = { docId, pageId, mode, newPageCount ->
                        // Keep ScanRoute underneath CropRoute so Retake / Next Scan pops right back to camera!
                        when (mode) {
                            ScanMode.SINGLE -> backStack.add(
                                CropRoute(
                                    docId = docId,
                                    pageId = pageId,
                                    isIdCardPreset = false,
                                    fromCamera = true,
                                    returnToCameraOnConfirm = false,
                                    openEnhanceOnConfirm = true,
                                    confirmLabel = "Next",
                                ),
                            )
                            ScanMode.ID_CARD -> {
                                if (newPageCount <= 1) {
                                    backStack.add(
                                        CropRoute(
                                            docId = docId,
                                            pageId = pageId,
                                            isIdCardPreset = true,
                                            fromCamera = true,
                                            returnToCameraOnConfirm = true,
                                            openEnhanceOnConfirm = false,
                                            confirmLabel = "Next: Back",
                                        ),
                                    )
                                } else {
                                    backStack.add(
                                        CropRoute(
                                            docId = docId,
                                            pageId = pageId,
                                            isIdCardPreset = true,
                                            fromCamera = true,
                                            returnToCameraOnConfirm = false,
                                            openEnhanceOnConfirm = true,
                                            confirmLabel = "Done",
                                        ),
                                    )
                                }
                            }
                            ScanMode.BATCH -> backStack.add(
                                CropRoute(
                                    docId = docId,
                                    pageId = pageId,
                                    isIdCardPreset = false,
                                    fromCamera = true,
                                    returnToCameraOnConfirm = true,
                                    openEnhanceOnConfirm = false,
                                    confirmLabel = "Next Scan",
                                    showFinishBatchButton = true,
                                ),
                            )
                        }
                    },
                    onFinishBatch = { docId ->
                        backStack.removeLastOrNull()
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
                    confirmLabel = key.confirmLabel,
                    showFinishBatchButton = key.showFinishBatchButton,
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
                    onFinishBatch = if (key.showFinishBatchButton) {
                        {
                            backStack.removeLastOrNull() // pop CropRoute
                            if (backStack.lastOrNull() is ScanRoute) {
                                backStack.removeLastOrNull() // pop ScanRoute
                            }
                            if (backStack.lastOrNull() !is DetailRoute) {
                                backStack.add(DetailRoute(key.docId))
                            }
                        }
                    } else null,
                    onConfirmed = {
                        if (key.returnToCameraOnConfirm) {
                            backStack.removeLastOrNull() // back to ScanRoute
                        } else {
                            backStack.removeLastOrNull() // pop CropRoute
                            if (key.fromCamera && backStack.lastOrNull() is ScanRoute) {
                                backStack.removeLastOrNull() // pop ScanRoute
                            }
                            if (key.openEnhanceOnConfirm) {
                                backStack.add(EnhanceRoute(docId = key.docId, pageId = key.pageId))
                            }
                        }
                    },
                )
            }
            entry<EnhanceRoute> { key ->
                EnhanceScreen(
                    container = container,
                    docId = key.docId,
                    pageId = key.pageId,
                    onBack = { backStack.removeLastOrNull() },
                    onCropCurrentPage = { currentPageId, isIdCard ->
                        backStack.add(
                            CropRoute(
                                docId = key.docId,
                                pageId = currentPageId,
                                isIdCardPreset = isIdCard,
                                fromCamera = false,
                                returnToCameraOnConfirm = false,
                                openEnhanceOnConfirm = false,
                                confirmLabel = "Confirm",
                            ),
                        )
                    },
                    onDocumentEmpty = {
                        backStack.removeLastOrNull()
                        if (backStack.lastOrNull() is DetailRoute) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onDone = {
                        backStack.removeLastOrNull()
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
                        backStack.add(ScanRoute(existingDocId = key.docId, isIdCardMode = isId))
                    },
                    onEnhancePage = { pageId ->
                        backStack.add(EnhanceRoute(docId = key.docId, pageId = pageId))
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
