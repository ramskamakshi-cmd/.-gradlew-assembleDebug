package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudTranslation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceText: String = "",
    val detectedLanguage: String = "",
    val languageCode: String = "",
    val englishTranslation: String = "",
    val pronunciationGuide: String = "",
    val nuanceNote: String = "",
    val alternativePhrasing: String = "",
    val tone: String = "Natural",
    val imageTranslation: Boolean = false,
    val saved: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
