package me.kamrulislam.skanner.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {

    // Folders
    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun countFolders(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity): Long

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolder(folderId: Long)

    // Documents (supports full-text search across title AND page OCR text)
    @Query(
        """
        SELECT DISTINCT d.* FROM documents d
        LEFT JOIN pages p ON p.documentId = d.id
        WHERE (:folderId IS NULL OR d.folderId = :folderId)
          AND (:query = '' OR d.title LIKE '%' || :query || '%' OR p.ocrText LIKE '%' || :query || '%')
        ORDER BY d.updatedAt DESC
        """,
    )
    fun observeDocuments(query: String, folderId: Long?): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    fun observeDocument(docId: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    suspend fun getDocument(docId: Long): DocumentEntity?

    @Query("SELECT * FROM documents WHERE id != :excludeId ORDER BY updatedAt DESC")
    suspend fun getOtherDocuments(excludeId: Long): List<DocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DocumentEntity): Long

    @Update
    suspend fun updateDocument(doc: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :docId")
    suspend fun deleteDocument(docId: Long)

    @Query("UPDATE documents SET lastCloudSyncAt = :syncTime, updatedAt = :syncTime WHERE id = :docId")
    suspend fun markCloudSynced(docId: Long, syncTime: Long)

    @Query("UPDATE documents SET title = :newTitle, updatedAt = :now WHERE id = :docId")
    suspend fun renameDocument(docId: Long, newTitle: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET folderId = :folderId, updatedAt = :now WHERE id = :docId")
    suspend fun moveDocumentToFolder(docId: Long, folderId: Long?, now: Long = System.currentTimeMillis())

    // Pages
    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY pageOrder ASC")
    fun observePages(docId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY pageOrder ASC")
    suspend fun getPages(docId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :pageId LIMIT 1")
    suspend fun getPage(pageId: Long): PageEntity?

    @Query("SELECT * FROM pages WHERE id = :pageId LIMIT 1")
    fun observePage(pageId: Long): Flow<PageEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: PageEntity): Long

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePage(pageId: Long)

    @Query(
        """
        UPDATE documents
        SET pageCount = (SELECT COUNT(*) FROM pages WHERE documentId = :docId),
            coverPath = (SELECT renderedPath FROM pages WHERE documentId = :docId ORDER BY pageOrder ASC LIMIT 1),
            updatedAt = :now
        WHERE id = :docId
        """,
    )
    suspend fun refreshDocumentSummary(docId: Long, now: Long = System.currentTimeMillis())
}
