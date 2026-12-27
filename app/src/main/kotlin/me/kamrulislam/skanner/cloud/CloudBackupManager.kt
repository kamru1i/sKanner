package me.kamrulislam.skanner.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class CloudBackupConfig(
    val autoBackupEnabled: Boolean = false,
    val safTreeUri: String? = null,
    val safFolderLabel: String? = null,
    val driveAccessToken: String = "",
    val lastStatus: String? = null,
) {
    val isConfigured: Boolean
        get() = !safTreeUri.isNullOrBlank() || driveAccessToken.isNotBlank()
}

/**
 * Zero-cost personal cloud backup manager.
 *
 * Supports two 100%-free methods:
 *  1. SAF Persistable Folder Sync (`ACTION_OPEN_DOCUMENT_TREE`) — user picks their own
 *     Google Drive / OneDrive / Nextcloud / local synced folder once with ZERO OAuth setup.
 *  2. Direct Google Drive REST v3 API (`/sKanner Backups/`) when a user supplies an OAuth token.
 */
class CloudBackupManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("skanner_cloud_prefs", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<CloudBackupConfig> = _config.asStateFlow()

    private fun loadConfig(): CloudBackupConfig = CloudBackupConfig(
        autoBackupEnabled = prefs.getBoolean(KEY_AUTO_BACKUP, false),
        safTreeUri = prefs.getString(KEY_SAF_URI, null),
        safFolderLabel = prefs.getString(KEY_SAF_LABEL, null),
        driveAccessToken = prefs.getString(KEY_DRIVE_TOKEN, "") ?: "",
        lastStatus = prefs.getString(KEY_LAST_STATUS, null),
    )

    fun saveSafFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        val label = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "Cloud Folder"
        prefs.edit()
            .putString(KEY_SAF_URI, uri.toString())
            .putString(KEY_SAF_LABEL, label)
            .putBoolean(KEY_AUTO_BACKUP, true)
            .putString(KEY_LAST_STATUS, "Linked to $label")
            .apply()
        _config.value = loadConfig()
    }

    fun clearSafFolder() {
        prefs.edit()
            .remove(KEY_SAF_URI)
            .remove(KEY_SAF_LABEL)
            .putString(KEY_LAST_STATUS, "Folder unlinked")
            .apply()
        _config.value = loadConfig()
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BACKUP, enabled).apply()
        _config.value = loadConfig()
    }

    fun saveDriveAccessToken(token: String) {
        prefs.edit()
            .putString(KEY_DRIVE_TOKEN, token.trim())
            .remove(KEY_DRIVE_FOLDER_ID)
            .apply()
        _config.value = loadConfig()
    }

    suspend fun backupPdf(pdfFile: File, displayName: String): Result<String> = withContext(Dispatchers.IO) {
        val current = _config.value
        if (!current.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("No backup folder or Google Drive token configured yet."),
            )
        }

        val cleanName = displayName
            .replace(Regex("""[\\/:*?"<>|]+"""), "_")
            .trim()
            .ifEmpty { "sKanner_scan" }
            .let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }

        val outcomes = mutableListOf<String>()
        var lastError: Throwable? = null

        // 1. SAF Cloud Folder Sync
        if (!current.safTreeUri.isNullOrBlank()) {
            val safResult = writeToSafFolder(Uri.parse(current.safTreeUri), pdfFile, cleanName)
            safResult
                .onSuccess { outcomes.add("Saved to ${current.safFolderLabel ?: "Cloud Folder"}") }
                .onFailure { lastError = it }
        }

        // 2. Direct Google Drive REST API v3
        if (current.driveAccessToken.isNotBlank()) {
            val driveRes = GoogleDriveRestBackupClient.uploadPdf(
                accessToken = current.driveAccessToken,
                pdfFile = pdfFile,
                displayName = cleanName,
                cachedFolderId = prefs.getString(KEY_DRIVE_FOLDER_ID, null),
                onFolderResolved = { id -> prefs.edit().putString(KEY_DRIVE_FOLDER_ID, id).apply() },
            )
            driveRes
                .onSuccess { outcomes.add("Uploaded to Google Drive") }
                .onFailure { lastError = it }
        }

        if (outcomes.isNotEmpty()) {
            val summary = outcomes.joinToString(" + ")
            prefs.edit().putString(KEY_LAST_STATUS, summary).apply()
            _config.value = loadConfig()
            Result.success(summary)
        } else {
            val err = lastError ?: IllegalStateException("Backup failed")
            prefs.edit().putString(KEY_LAST_STATUS, "Failed: ${err.message?.take(60)}").apply()
            _config.value = loadConfig()
            Result.failure(err)
        }
    }

    private fun writeToSafFolder(treeUri: Uri, pdfFile: File, fileName: String): Result<Unit> = runCatching {
        val dir = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Cannot access selected folder. Please re-select it in Settings.")
        // Overwrite existing file with same name or create a new one
        dir.findFile(fileName)?.delete()
        val created = dir.createFile("application/pdf", fileName)
            ?: error("Cannot create $fileName in selected folder.")
        context.contentResolver.openOutputStream(created.uri)?.use { out ->
            FileInputStream(pdfFile).use { input -> input.copyTo(out) }
        } ?: error("Failed writing to cloud folder stream.")
    }

    companion object {
        private const val KEY_AUTO_BACKUP = "auto_backup_enabled"
        private const val KEY_SAF_URI = "saf_tree_uri"
        private const val KEY_SAF_LABEL = "saf_folder_label"
        private const val KEY_DRIVE_TOKEN = "drive_access_token"
        private const val KEY_DRIVE_FOLDER_ID = "drive_folder_id"
        private const val KEY_LAST_STATUS = "last_status"
    }
}
