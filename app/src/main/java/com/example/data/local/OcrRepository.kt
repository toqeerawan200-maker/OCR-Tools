package com.example.data.local

import com.example.data.remote.CloudDocument
import com.example.data.remote.CloudSyncRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.File

class OcrRepository(
    private val dao: OcrDao,
    private val cloudSync: CloudSyncRepository? = null
) {
    val documents: Flow<List<DocumentEntity>> = dao.observeAllDocuments()

    fun observeCloudDocuments(): Flow<List<CloudDocument>> {
        val sync = cloudSync ?: return emptyFlow()
        if (Firebase.auth.currentUser?.uid.isNullOrBlank()) return emptyFlow()
        return sync.observeCloudDocuments()
    }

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
        val pages = (1..totalPages).map { pageNum ->
            PageEntity(
                documentId = docId,
                pageNumber = pageNum,
                status = PageStatus.PENDING.name,
                updatedAt = now
            )
        }
        dao.insertPages(pages)

        if (!Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            cloudSync?.upsertDocument(entity.copy(id = docId))
        }
        return docId
    }

    suspend fun deleteDocument(doc: DocumentEntity) {
        dao.deleteDocumentById(doc.id)
        runCatching {
            val file = File(doc.localPdfPath)
            if (file.exists()) file.delete()
        }
        if (!Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            cloudSync?.deleteDocument(doc.id)
        }
    }

    suspend fun updatePageText(docId: Long, pageNumber: Int, text: String) {
        dao.updatePageText(docId, pageNumber, text)
        dao.touchDocument(docId)
        if (!Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            val page = dao.getPage(docId, pageNumber)
            if (page != null) {
                cloudSync?.upsertPage(docId, page)
            }
        }
    }

    suspend fun updatePageStatus(
        docId: Long,
        pageNumber: Int,
        status: PageStatus,
        errorMessage: String?,
        attempts: Int
    ) {
        dao.updatePageStatus(docId, pageNumber, status.name, errorMessage, attempts)
        if (status == PageStatus.FAILED && !Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            val page = dao.getPage(docId, pageNumber)
            if (page != null) {
                cloudSync?.upsertPage(docId, page)
            }
        }
    }

    suspend fun savePageResult(
        docId: Long,
        pageNumber: Int,
        text: String,
        attempts: Int
    ) {
        dao.savePageResult(docId, pageNumber, text, PageStatus.COMPLETED.name, attempts)
        if (!Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            val page = dao.getPage(docId, pageNumber)
            if (page != null) {
                cloudSync?.upsertPage(docId, page)
            }
        }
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
        if (!Firebase.auth.currentUser?.uid.isNullOrBlank()) {
            val updatedDoc = dao.getDocumentById(docId)
            if (updatedDoc != null) {
                cloudSync?.upsertDocument(updatedDoc)
            }
        }
    }

    suspend fun resetInterruptedJobs() {
        dao.resetInterruptedPages()
        dao.resetInterruptedDocuments()
    }
}
