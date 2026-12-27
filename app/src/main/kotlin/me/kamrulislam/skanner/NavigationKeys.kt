package me.kamrulislam.skanner

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute : NavKey
@Serializable data class ScanRoute(
    val existingDocId: Long = -1L,
    val isIdCardMode: Boolean = false,
) : NavKey
@Serializable data class CropRoute(
    val docId: Long,
    val pageId: Long,
    val isIdCardPreset: Boolean = false,
    val fromCamera: Boolean = false,
    val returnToCameraOnConfirm: Boolean = false,
    val openEnhanceOnConfirm: Boolean = false,
    val confirmLabel: String = "Confirm",
    val showFinishBatchButton: Boolean = false,
) : NavKey
@Serializable data class EnhanceRoute(
    val docId: Long,
    val pageId: Long,
) : NavKey
@Serializable data class DetailRoute(val docId: Long) : NavKey
@Serializable data object SettingsRoute : NavKey
