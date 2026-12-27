package me.kamrulislam.skanner

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import me.kamrulislam.skanner.ui.crop.CropCornerScreen
import me.kamrulislam.skanner.ui.detail.DocumentDetailScreen
import me.kamrulislam.skanner.ui.enhance.EnhanceScreen
import me.kamrulislam.skanner.ui.home.HomeScreen
import me.kamrulislam.skanner.ui.scan.ScanScreen
import me.kamrulislam.skanner.ui.settings.SettingsScreen

@Composable
fun MainNavigation(container: AppContainer) {
    val backStack = rememberNavBackStack(HomeRoute)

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
                    onSettingsClick = { backStack.add(SettingsRoute) },
                )
            }
            entry<ScanRoute> { key ->
                ScanScreen(
                    container = container,
                    existingDocId = key.existingDocId.takeIf { it > 0L },
                    initialIdCardMode = key.isIdCardMode,
                    onBack = { backStack.removeLastOrNull() },
                    onSingleCaptured = { docId, pageId ->
                        backStack.removeLastOrNull()
                        backStack.add(CropRoute(docId = docId, pageId = pageId, goToEnhanceAfter = true))
                    },
                    onFinishBatch = { docId ->
                        backStack.removeLastOrNull()
                        backStack.add(DetailRoute(docId))
                    },
                )
            }
            entry<CropRoute> { key ->
                CropCornerScreen(
                    container = container,
                    docId = key.docId,
                    pageId = key.pageId,
                    onBack = { backStack.removeLastOrNull() },
                    onConfirmed = {
                        backStack.removeLastOrNull()
                        if (key.goToEnhanceAfter) {
                            backStack.add(EnhanceRoute(docId = key.docId, pageId = key.pageId))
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
                    onCropPage = { pageId ->
                        backStack.add(CropRoute(docId = key.docId, pageId = pageId, goToEnhanceAfter = false))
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
