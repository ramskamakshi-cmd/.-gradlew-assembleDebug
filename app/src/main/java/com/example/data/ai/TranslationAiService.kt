package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Collections

private const val TAG = "TranslationAiService"
private const val FAST_LITE_MODEL = "gemini-3.5-flash-lite"
private const val VISION_PRIMARY_MODEL = "gemini-4-hydrogen"
private const val TEXT_PRIMARY_TIMEOUT_MS = 12_000L
private const val TEXT_FALLBACK_TIMEOUT_MS = 20_000L
private const val IMAGE_PRIMARY_TIMEOUT_MS = 15_000L
private const val IMAGE_FALLBACK_TIMEOUT_MS = 25_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class TranslationTone(val apiLabel: String, val instructionHint: String) {
    NATURAL(
        apiLabel = "Natural",
        instructionHint = "natural, fluent everyday English"
    ),
    FORMAL(
        apiLabel = "Formal",
        instructionHint = "polished, formal English"
    ),
    LITERAL(
        apiLabel = "Literal",
        instructionHint = "faithful, literal English"
    )
}

data class TranslationResult(
    val detectedLanguage: String,
    val languageCode: String,
    val extractedSourceText: String,
    val englishTranslation: String,
    val pronunciationGuide: String,
    val nuanceNote: String,
    val alternativePhrasing: String,
    val tone: TranslationTone,
    val isImageTranslation: Boolean
)

class TranslationAiService {

    private val textCache: MutableMap<Pair<String, TranslationTone>, TranslationResult> =
        Collections.synchronizedMap(
            object : LinkedHashMap<Pair<String, TranslationTone>, TranslationResult>(32, 0.75f, true) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<Pair<String, TranslationTone>, TranslationResult>?
                ): Boolean = size > 40
            }
        )

    private val textTranslationSchema = Schema.obj(
        properties = mapOf(
            "englishTranslation" to Schema.string(
                description = "Accurate translation into English matching the requested tone"
            ),
            "detectedLanguage" to Schema.string(
                description = "Source language English name (e.g., Japanese, Spanish, Arabic)"
            ),
            "languageCode" to Schema.string(
                description = "Uppercase 2-to-3 letter ISO language code (e.g., JA, ES, AR)"
            ),
            "pronunciationGuide" to Schema.string(
                description = "Romanization for non-Latin scripts only; empty string for Latin scripts"
            ),
            "alternativePhrasing" to Schema.string(
                description = "One brief alternative English phrasing if helpful; otherwise empty string"
            ),
            "nuanceNote" to Schema.string(
                description = "One brief sentence on idiom or tone only if notable; otherwise empty string"
            )
        ),
        optionalProperties = listOf("pronunciationGuide", "alternativePhrasing", "nuanceNote")
    )

    private val imageTranslationSchema = Schema.obj(
        properties = mapOf(
            "englishTranslation" to Schema.string(
                description = "Accurate English translation of all readable text in the image"
            ),
            "detectedLanguage" to Schema.string(
                description = "Source language English name (or None if no text)"
            ),
            "languageCode" to Schema.string(
                description = "Uppercase 2-to-3 letter ISO language code (or NA if no text)"
            ),
            "extractedSourceText" to Schema.string(
                description = "Exact text transcribed from the image"
            ),
            "pronunciationGuide" to Schema.string(
                description = "Romanization for non-Latin scripts only; empty string otherwise"
            ),
            "alternativePhrasing" to Schema.string(
                description = "One brief alternative English phrasing if helpful; otherwise empty string"
            ),
            "nuanceNote" to Schema.string(
                description = "One brief sentence on context only if notable; otherwise empty string"
            )
        ),
        optionalProperties = listOf("pronunciationGuide", "alternativePhrasing", "nuanceNote")
    )

    private val systemPrompt = content {
        text(
            "You are Lingua, a fast, accurate translator converting any language into clear English. " +
                "Preserve numbers, names, and meaning. Be concise in optional notes."
        )
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int
    ): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )
    }

    // For latency-sensitive interactive text translation, use gemini-3.5-flash-lite with MINIMAL thinking first.
    private val fastTextModel by lazy {
        createModel(
            modelName = FAST_LITE_MODEL,
            level = ThinkingLevel.MINIMAL,
            schema = textTranslationSchema,
            maxTokens = 2048
        )
    }

    private val textFallbackModel by lazy {
        createModel(
            modelName = VISION_PRIMARY_MODEL,
            level = ThinkingLevel.LOW,
            schema = textTranslationSchema,
            maxTokens = 2048
        )
    }

    // For multimodal vision OCR + translation, pair gemini-4-hydrogen (LOW) with gemini-3.5-flash-lite (MINIMAL).
    private val imagePrimaryModel by lazy {
        createModel(
            modelName = VISION_PRIMARY_MODEL,
            level = ThinkingLevel.LOW,
            schema = imageTranslationSchema,
            maxTokens = 3072
        )
    }

    private val imageFallbackModel by lazy {
        createModel(
            modelName = FAST_LITE_MODEL,
            level = ThinkingLevel.MINIMAL,
            schema = imageTranslationSchema,
            maxTokens = 3072
        )
    }

    suspend fun translateText(
        sourceText: String,
        tone: TranslationTone,
        onStreamUpdate: (receivedChars: Int, partialEnglish: String) -> Unit = { _, _ -> }
    ): TranslationResult {
        val trimmed = sourceText.trim()
        val cacheKey = trimmed to tone
        textCache[cacheKey]?.let { cached ->
            return cached
        }

        val prompt = content {
            text(
                "Translate to ${tone.instructionHint} and return JSON with englishTranslation first.\n" +
                    "Text: $trimmed"
            )
        }
        val result = executeTranslation(
            primary = fastTextModel,
            fallback = textFallbackModel,
            primaryTimeoutMs = TEXT_PRIMARY_TIMEOUT_MS,
            fallbackTimeoutMs = TEXT_FALLBACK_TIMEOUT_MS,
            prompt = prompt,
            fallbackSource = trimmed,
            tone = tone,
            isImageTranslation = false,
            onStreamUpdate = onStreamUpdate
        )
        textCache[cacheKey] = result
        return result
    }

    suspend fun translateImage(
        bitmap: Bitmap,
        optionalContext: String,
        tone: TranslationTone,
        onStreamUpdate: (receivedChars: Int, partialEnglish: String) -> Unit = { _, _ -> }
    ): TranslationResult {
        val scaledBitmap = scaleBitmapForInference(bitmap)
        val prompt = content {
            image(scaledBitmap)
            val contextClause = if (optionalContext.isNotBlank()) {
                " Context: ${optionalContext.trim()}."
            } else {
                ""
            }
            text(
                "Transcribe visible text into extractedSourceText, detect its language, and translate into " +
                    "${tone.instructionHint}. If no readable text exists, set languageCode to NA and " +
                    "englishTranslation to 'No readable text was found in this image.'.$contextClause"
            )
        }
        return executeTranslation(
            primary = imagePrimaryModel,
            fallback = imageFallbackModel,
            primaryTimeoutMs = IMAGE_PRIMARY_TIMEOUT_MS,
            fallbackTimeoutMs = IMAGE_FALLBACK_TIMEOUT_MS,
            prompt = prompt,
            fallbackSource = optionalContext.trim(),
            tone = tone,
            isImageTranslation = true,
            onStreamUpdate = onStreamUpdate
        )
    }

    private suspend fun executeTranslation(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long,
        fallbackTimeoutMs: Long,
        prompt: Content,
        fallbackSource: String,
        tone: TranslationTone,
        isImageTranslation: Boolean,
        onStreamUpdate: (receivedChars: Int, partialEnglish: String) -> Unit
    ): TranslationResult {
        val jsonString = runWithFallback(
            primary = primary,
            fallback = fallback,
            primaryTimeoutMs = primaryTimeoutMs,
            fallbackTimeoutMs = fallbackTimeoutMs
        ) { model ->
            val buffer = StringBuilder()
            var receivedChars = 0
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    receivedChars += delta.length
                    val partialEnglish = extractPartialJsonStringField(buffer, "englishTranslation")
                    onStreamUpdate(receivedChars, partialEnglish)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Translator returned an empty response.")
        }

        val json = JSONObject(jsonString)
        val detectedLanguage = json.optString("detectedLanguage").ifBlank { "Auto-detected" }
        val languageCode = json.optString("languageCode").ifBlank { "AUTO" }.uppercase()
        val extractedSource = if (isImageTranslation) {
            json.optString("extractedSourceText").ifBlank { fallbackSource }
        } else {
            fallbackSource
        }
        val englishTranslation = json.optString("englishTranslation").trim()
        if (englishTranslation.isBlank()) {
            throw IllegalStateException("Could not extract an English translation.")
        }

        return TranslationResult(
            detectedLanguage = detectedLanguage,
            languageCode = languageCode,
            extractedSourceText = extractedSource,
            englishTranslation = englishTranslation,
            pronunciationGuide = json.optString("pronunciationGuide").trim(),
            nuanceNote = json.optString("nuanceNote").trim(),
            alternativePhrasing = json.optString("alternativePhrasing").trim(),
            tone = tone,
            isImageTranslation = isImageTranslation
        )
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long,
        fallbackTimeoutMs: Long,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(fallbackTimeoutMs) { block(fallback) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun extractPartialJsonStringField(buffer: CharSequence, fieldName: String): String {
        val keyToken = "\"$fieldName\""
        val keyIdx = buffer.indexOf(keyToken)
        if (keyIdx < 0) return ""
        var i = keyIdx + keyToken.length
        while (i < buffer.length && (buffer[i] == ' ' || buffer[i] == ':' || buffer[i] == '\n' || buffer[i] == '\t')) {
            i++
        }
        if (i >= buffer.length || buffer[i] != '"') return ""
        i++ // skip opening quote
        val out = StringBuilder()
        var escaped = false
        while (i < buffer.length) {
            val ch = buffer[i]
            if (escaped) {
                when (ch) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> {}
                    '"', '\\', '/' -> out.append(ch)
                    else -> out.append(ch)
                }
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                break
            } else {
                out.append(ch)
            }
            i++
        }
        return out.toString()
    }

    private fun scaleBitmapForInference(source: Bitmap, maxDimension: Int = 1024): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDimension && height <= maxDimension) {
            return source
        }
        val ratio = minOf(
            maxDimension.toFloat() / width.toFloat(),
            maxDimension.toFloat() / height.toFloat()
        )
        val targetW = (width * ratio).toInt().coerceAtLeast(1)
        val targetH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}
