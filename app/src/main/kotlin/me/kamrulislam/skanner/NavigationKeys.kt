package me.kamrulislam.skanner

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
enum class EnhanceContinuation {
    EDIT_EXISTING,
    SINGLE_CAPTURE,
    ID_CARD_FRONT_CAPTURE,
    BATCH_CAPTURE,
}

@Serializable data object HomeRoute : NavKey
@Serializable data class ScanRoute(
    val existingDocId: Long = -1L,
    val isIdCardMode: Boolean = false,
    val initialModeName: String = "",
) : NavKey
@Serializable data class CropRoute(
    val docId: Long,
    val pageId: Long,
    val isIdCardPreset: Boolean = false,
    val fromCamera: Boolean = false,
    val isReCropFromEditor: Boolean = false,
    val continuationAfterCrop: EnhanceContinuation = EnhanceContinuation.SINGLE_CAPTURE,
) : NavKey
@Serializable data class EnhanceRoute(
    val docId: Long,
    val pageId: Long,
    val fromCamera: Boolean = false,
    val continuation: EnhanceContinuation = EnhanceContinuation.EDIT_EXISTING,
) : NavKey
@Serializable data class DetailRoute(val docId: Long) : NavKey
@Serializable data object SettingsRoute : NavKey
