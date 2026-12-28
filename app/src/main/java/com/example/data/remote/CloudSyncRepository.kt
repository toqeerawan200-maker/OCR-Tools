package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.PageEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Syncs per-user OCR document metadata and extracted RTL page texts to the named
 * Firestore database configured in R.string.firestore_database_id.
 * Never self-authenticates; always verifies an active Google-signed-in user via requireUserId().
 */
class CloudSyncRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun docKey(localDocId: Long): String = "doc_$localDocId"

    private fun pageKey(pageNumber: Int): String = "page_$pageNumber"

    fun observeCloudDocuments(): Flow<List<CloudDocument>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/documents"
        emitAll(
            db.collection("users").document(uid).collection("documents")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudDocument::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertDocument(doc: DocumentEntity): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documents/${docKey(doc.id)}"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("documents").document(docKey(doc.id))
            docPath = ref.path
            val safeTitle = doc.title.trim().take(200).ifBlank { "دستاویز" }
            val safeFile = doc.originalFileName.trim().take(255).ifBlank { "document.pdf" }
            val safeModel = doc.modelUsed.trim().take(120).ifBlank { "gemini-4-hydrogen" }
            val total = doc.totalPages.coerceIn(1, 5000).toLong()
            val completed = doc.completedPages.coerceIn(0, 5000).toLong()
            val failed = doc.failedPages.coerceIn(0, 5000).toLong()
            val status = if (doc.status in VALID_DOC_STATUSES) doc.status else "PENDING"

            val existing = ref.get().await()
            if (existing.exists()) {
                ref.update(
                    mapOf(
                        "title" to safeTitle,
                        "completedPages" to completed,
                        "failedPages" to failed,
                        "status" to status,
                        "modelUsed" to safeModel,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "title" to safeTitle,
                        "originalFileName" to safeFile,
                        "totalPages" to total,
                        "completedPages" to completed,
                        "failedPages" to failed,
                        "status" to status,
                        "modelUsed" to safeModel,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertPage(docId: Long, page: PageEntity): Result<Unit> {
        var pagePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documents/${docKey(docId)}/pages/${pageKey(page.pageNumber)}"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
                .collection("documents").document(docKey(docId))
                .collection("pages").document(pageKey(page.pageNumber))
            pagePath = ref.path
            val safeText = page.extractedText.take(300_000)
            val safePageNum = page.pageNumber.coerceIn(1, 5000).toLong()
            val safeStatus = if (page.status in VALID_PAGE_STATUSES) page.status else "PENDING"
            val safeError = page.errorMessage?.take(2000)?.takeIf { it.isNotBlank() }

            val existing = ref.get().await()
            if (existing.exists()) {
                val updates = mutableMapOf<String, Any?>(
                    "extractedText" to safeText,
                    "status" to safeStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (safeError != null) {
                    updates["errorMessage"] = safeError
                }
                ref.update(updates.filterValues { it != null }).await()
            } else {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "pageNumber" to safePageNum,
                    "extractedText" to safeText,
                    "status" to safeStatus,
                    "errorMessage" to safeError,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, pagePath)
            Result.failure(e)
        }
    }

    suspend fun deleteDocument(localDocId: Long): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documents/${docKey(localDocId)}"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
                .collection("documents").document(docKey(localDocId))
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun fetchCloudPages(cloudDocId: String): Result<List<CloudPage>> {
        var pagesPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documents/$cloudDocId/pages"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
                .collection("documents").document(cloudDocId)
                .collection("pages")
            pagesPath = ref.path
            val snapshot = ref.get().await()
            val pages = snapshot.toObjects(
                CloudPage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedBy { it.pageNumber }
            Result.success(pages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, pagesPath)
            Result.failure(e)
        }
    }

    companion object {
        private val VALID_DOC_STATUSES = setOf(
            "PENDING",
            "PROCESSING",
            "RATE_LIMITED",
            "PAUSED",
            "COMPLETED",
            "COMPLETED_WITH_ERRORS"
        )
        private val VALID_PAGE_STATUSES = setOf(
            "PENDING",
            "PROCESSING",
            "RATE_LIMITED",
            "COMPLETED",
            "FAILED"
        )
    }
}
