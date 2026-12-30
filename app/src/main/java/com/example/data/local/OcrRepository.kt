package com.example.data.local

import kotlinx.coroutines.flow.Flow
import java.io.File

class OcrRepository(private val dao: OcrDao) {
    val documents: Flow<List<DocumentEntity>> = dao.observeAllDocuments()

    fun observeDocument(docId: Long): Flow<DocumentEntity?> = dao.observeDocument(docId)

    fun observePages(docId: Long): Flow<List<PageEntity>> = dao.observePages(docId)

    suspend fun getDocumentById(docId: Long): DocumentEntity? = dao.getDocumentById(docId)

    suspend fun getPagesOnce(docId: Long): List<PageEntity> = dao.getPagesOnce(docId)

    suspend fun createDocumentWithPages(
        title: String,
        originalFileName: String,
        localPdfPath: String,
        totalPages: Int,
        modelUsed: String
    ): Long {
        val now = System.currentTimeMillis()
        val entity = DocumentEntity(
            title = title,
            originalFileName = originalFileName,
            localPdfPath = localPdfPath,
            totalPages = totalPages,
            status = DocumentStatus.PENDING.name,
            modelUsed = modelUsed,
            createdAt = now,
            updatedAt = now
        )
        val docId = dao.insertDocument(entity)
        val pageChunkSize = 200
        var start = 1
        while (start <= totalPages) {
            val end = minOf(start + pageChunkSize - 1, totalPages)
            val chunk = (start..end).map { pageNum ->
                PageEntity(
                    documentId = docId,
                    pageNumber = pageNum,
                    status = PageStatus.PENDING.name,
                    updatedAt = now
                )
            }
            dao.insertPages(chunk)
            start = end + 1
        }
        return docId
    }

    suspend fun deleteDocument(doc: DocumentEntity) {
        dao.deleteDocumentById(doc.id)
        runCatching {
            val file = File(doc.localPdfPath)
            if (file.exists()) file.delete()
        }
    }

    suspend fun updatePageText(docId: Long, pageNumber: Int, text: String) {
        dao.updatePageText(docId, pageNumber, text)
        dao.touchDocument(docId)
    }

    suspend fun updatePageStatus(
        docId: Long,
        pageNumber: Int,
        status: PageStatus,
        errorMessage: String?,
        attempts: Int
    ) {
        dao.updatePageStatus(docId, pageNumber, status.name, errorMessage, attempts)
    }

    suspend fun savePageResult(
        docId: Long,
        pageNumber: Int,
        text: String,
        attempts: Int
    ) {
        dao.savePageResult(docId, pageNumber, text, PageStatus.COMPLETED.name, attempts)
    }

    suspend fun syncDocumentCounters(
        docId: Long,
        overrideStatus: DocumentStatus? = null,
        lastError: String? = null,
        modelUsed: String? = null
    ) {
        val doc = dao.getDocumentById(docId) ?: return
        val completed = dao.countCompletedPages(docId)
        val failed = dao.countFailedPages(docId)
        val status = overrideStatus ?: when {
            completed == doc.totalPages && failed == 0 -> DocumentStatus.COMPLETED
            completed + failed >= doc.totalPages && failed > 0 -> DocumentStatus.COMPLETED_WITH_ERRORS
            else -> DocumentStatus.PAUSED
        }
        if (modelUsed != null) {
            dao.updateDocumentProgress(
                docId = docId,
                status = status.name,
                completedPages = completed,
                failedPages = failed,
                lastError = lastError,
                modelUsed = modelUsed
            )
        } else {
            dao.updateDocumentStats(
                docId = docId,
                status = status.name,
                completedPages = completed,
                failedPages = failed,
                lastError = lastError
            )
        }
    }

    suspend fun resetInterruptedJobs() {
        dao.resetInterruptedPages()
        dao.resetInterruptedDocuments()
    }
}
