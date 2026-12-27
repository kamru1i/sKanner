package me.kamrulislam.skanner

import android.content.Context
import me.kamrulislam.skanner.cloud.CloudBackupManager
import me.kamrulislam.skanner.data.db.SkannerDatabase
import me.kamrulislam.skanner.data.repository.DocumentRepository
import me.kamrulislam.skanner.data.storage.FileStorageManager
import me.kamrulislam.skanner.update.AppUpdateChecker

/**
 * Lightweight manual dependency container (avoids Hilt/KSP/AGP 9 bytecode mismatch).
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: SkannerDatabase by lazy { SkannerDatabase.getInstance(appContext) }
    val storage: FileStorageManager by lazy { FileStorageManager(appContext) }
    val repository: DocumentRepository by lazy { DocumentRepository(database.documentDao(), storage) }
    val cloudBackup: CloudBackupManager by lazy { CloudBackupManager(appContext) }
    val updateChecker: AppUpdateChecker by lazy { AppUpdateChecker(appContext) }
}
