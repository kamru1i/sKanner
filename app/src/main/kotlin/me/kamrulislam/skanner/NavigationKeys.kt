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
    val goToEnhanceAfter: Boolean = true,
) : NavKey
@Serializable data class EnhanceRoute(
    val docId: Long,
    val pageId: Long,
) : NavKey
@Serializable data class DetailRoute(val docId: Long) : NavKey
@Serializable data object SettingsRoute : NavKey
