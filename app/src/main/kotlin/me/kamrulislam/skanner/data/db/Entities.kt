package me.kamrulislam.skanner.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import me.kamrulislam.skanner.cv.FilterType

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("folderId")],
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val folderId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pageCount: Int = 0,
    val coverPath: String? = null,
    val isIdCardMode: Boolean = false,
    val lastCloudSyncAt: Long? = null,
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val pageOrder: Int,
    val rawPath: String,
    val warpedPath: String,
    val renderedPath: String,
    val cropPointsJson: String,
    val rotationDeg: Int = 0,
    val filterType: String = FilterType.AUTO_ENHANCE.name,
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val sharpness: Float = 28f,
    val shadowClean: Float = 80f,
    val ocrText: String = "",
    val ocrBlocksJson: String = "",
)
