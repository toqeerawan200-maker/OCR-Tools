package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val originalFileName: String,
    val localPdfPath: String,
    val totalPages: Int,
    val completedPages: Int = 0,
    val failedPages: Int = 0,
    val status: String = DocumentStatus.PENDING.name,
    val lastError: String? = null,
    val modelUsed: String = OcrConstants.DEFAULT_MODEL,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val documentStatus: DocumentStatus
        get() = runCatching { DocumentStatus.valueOf(status) }.getOrDefault(DocumentStatus.PENDING)
}

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["documentId", "pageNumber"], unique = true),
        Index(value = ["documentId"])
    ]
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val pageNumber: Int, // 1-based for display
    val extractedText: String = "",
    val status: String = PageStatus.PENDING.name,
    val attempts: Int = 0,
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val pageStatus: PageStatus
        get() = runCatching { PageStatus.valueOf(status) }.getOrDefault(PageStatus.PENDING)
}
