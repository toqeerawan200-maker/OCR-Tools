package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OcrDao {
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    fun observeDocument(docId: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    suspend fun getDocumentById(docId: Long): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DocumentEntity): Long

    @Query("DELETE FROM documents WHERE id = :docId")
    suspend fun deleteDocumentById(docId: Long)

    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY pageNumber ASC")
    fun observePages(docId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY pageNumber ASC")
    suspend fun getPagesOnce(docId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE documentId = :docId AND pageNumber = :pageNumber LIMIT 1")
    suspend fun getPage(docId: Long, pageNumber: Int): PageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>)

    @Query(
        "UPDATE pages SET status = :status, errorMessage = :errorMessage, attempts = :attempts, updatedAt = :updatedAt " +
            "WHERE documentId = :docId AND pageNumber = :pageNumber"
    )
    suspend fun updatePageStatus(
        docId: Long,
        pageNumber: Int,
        status: String,
        errorMessage: String?,
        attempts: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE pages SET extractedText = :text, status = :status, errorMessage = NULL, attempts = :attempts, updatedAt = :updatedAt " +
            "WHERE documentId = :docId AND pageNumber = :pageNumber"
    )
    suspend fun savePageResult(
        docId: Long,
        pageNumber: Int,
        text: String,
        status: String = PageStatus.COMPLETED.name,
        attempts: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE pages SET extractedText = :text, updatedAt = :updatedAt " +
            "WHERE documentId = :docId AND pageNumber = :pageNumber"
    )
    suspend fun updatePageText(
        docId: Long,
        pageNumber: Int,
        text: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE documents SET status = :status, completedPages = :completedPages, failedPages = :failedPages, " +
            "lastError = :lastError, modelUsed = :modelUsed, updatedAt = :updatedAt WHERE id = :docId"
    )
    suspend fun updateDocumentProgress(
        docId: Long,
        status: String,
        completedPages: Int,
        failedPages: Int,
        lastError: String?,
        modelUsed: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE documents SET status = :status, completedPages = :completedPages, failedPages = :failedPages, " +
            "lastError = :lastError, updatedAt = :updatedAt WHERE id = :docId"
    )
    suspend fun updateDocumentStats(
        docId: Long,
        status: String,
        completedPages: Int,
        failedPages: Int,
        lastError: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT COUNT(*) FROM pages WHERE documentId = :docId AND status = 'COMPLETED'")
    suspend fun countCompletedPages(docId: Long): Int

    @Query("SELECT COUNT(*) FROM pages WHERE documentId = :docId AND status = 'FAILED'")
    suspend fun countFailedPages(docId: Long): Int

    @Query(
        "UPDATE pages SET status = 'PENDING', updatedAt = :now " +
            "WHERE status = 'PROCESSING' OR status = 'RATE_LIMITED'"
    )
    suspend fun resetInterruptedPages(now: Long = System.currentTimeMillis())

    @Query(
        "UPDATE documents SET status = 'PAUSED', updatedAt = :now " +
            "WHERE status = 'PROCESSING' OR status = 'RATE_LIMITED'"
    )
    suspend fun resetInterruptedDocuments(now: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET updatedAt = :updatedAt WHERE id = :docId")
    suspend fun touchDocument(docId: Long, updatedAt: Long = System.currentTimeMillis())
}
