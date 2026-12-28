package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val originalFileName: String = "",
    val totalPages: Long = 1L,
    val completedPages: Long = 0L,
    val failedPages: Long = 0L,
    val status: String = "PENDING",
    val modelUsed: String = "gemini-4-hydrogen",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudPage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val pageNumber: Long = 1L,
    val extractedText: String = "",
    val status: String = "PENDING",
    val errorMessage: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
