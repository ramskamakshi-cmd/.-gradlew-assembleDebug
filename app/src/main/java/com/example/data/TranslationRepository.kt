package com.example.data

import android.graphics.Bitmap
import com.example.data.ai.TranslationAiService
import com.example.data.ai.TranslationResult
import com.example.data.ai.TranslationTone
import com.example.data.remote.CloudTranslation
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class TranslationRepository(
    private val db: FirebaseFirestore,
    private val aiService: TranslationAiService,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeHistory(userId: String): Flow<List<CloudTranslation>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/translations"
        emitAll(
            db.collection("users")
                .document(userId)
                .collection("translations")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudTranslation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun translateText(
        sourceText: String,
        tone: TranslationTone,
        onStreamUpdate: (receivedChars: Int, partialEnglish: String) -> Unit = { _, _ -> }
    ): TranslationResult {
        val boundedInput = sourceText.trim().take(5000)
        return aiService.translateText(
            sourceText = boundedInput,
            tone = tone,
            onStreamUpdate = onStreamUpdate
        )
    }

    suspend fun translateImage(
        bitmap: Bitmap,
        optionalContext: String,
        tone: TranslationTone,
        onStreamUpdate: (receivedChars: Int, partialEnglish: String) -> Unit = { _, _ -> }
    ): TranslationResult {
        val boundedContext = optionalContext.trim().take(1000)
        return aiService.translateImage(
            bitmap = bitmap,
            optionalContext = boundedContext,
            tone = tone,
            onStreamUpdate = onStreamUpdate
        )
    }

    fun allocateTranslationId(userId: String): String {
        if (userId.isBlank()) return ""
        return db.collection("users").document(userId).collection("translations").document().id
    }

    suspend fun saveTranslation(
        userId: String,
        translationId: String,
        result: TranslationResult
    ): Result<Unit> {
        if (result.languageCode == "NA") return Result.success(Unit)
        var docPath = "users/$userId/translations/$translationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(translationId.isNotBlank()) { "Translation ID must not be blank." }
            val docRef = db.collection("users")
                .document(uid)
                .collection("translations")
                .document(translationId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "sourceText" to result.extractedSourceText.ifBlank { "(Image text)" }.take(5000),
                "detectedLanguage" to result.detectedLanguage.ifBlank { "Auto-detected" }.take(100),
                "languageCode" to result.languageCode.ifBlank { "AUTO" }.take(16),
                "englishTranslation" to result.englishTranslation.take(8000),
                "pronunciationGuide" to result.pronunciationGuide.take(5000),
                "nuanceNote" to result.nuanceNote.take(2000),
                "alternativePhrasing" to result.alternativePhrasing.take(5000),
                "tone" to result.tone.apiLabel,
                "imageTranslation" to result.isImageTranslation,
                "saved" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setSaved(userId: String, translationId: String, saved: Boolean): Result<Unit> {
        var docPath = "users/$userId/translations/$translationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(translationId.isNotBlank()) { "Translation ID must not be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("translations").document(translationId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "saved" to saved,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteById(userId: String, translationId: String): Result<Unit> {
        var docPath = "users/$userId/translations/$translationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            require(translationId.isNotBlank()) { "Translation ID must not be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("translations").document(translationId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearUnsaved(userId: String): Result<Unit> {
        val colPath = "users/$userId/translations"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            val snapshot = db.collection("users").document(uid)
                .collection("translations")
                .whereEqualTo("saved", false)
                .get()
                .await()
            if (snapshot.isEmpty) {
                return Result.success(Unit)
            }
            snapshot.documents.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colPath)
            Result.failure(e)
        }
    }
}
