package com.example.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.data.local.OcrConstants
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "FirebaseGeminiOcr"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val PING_PRIMARY_TIMEOUT_MS = 15_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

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

/**
 * Firebase AI Logic (keyless, App Check authenticated) OCR client.
 * Uses supported Gemini models with matched ThinkingLevel, streaming output,
 * and split-timeout failover to gemini-3.5-flash-lite on transient errors.
 * Decoded page bitmaps are recycled immediately and never exposed to the UI.
 */
class FirebaseGeminiOcrClient {

    private val hydrogenModel by lazy {
        createModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val flashLiteModel by lazy {
        createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val flash38Model by lazy {
        createModel("gemini-3.8-flash", ThinkingLevel.LOW)
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.0f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun resolvePrimaryModel(modelId: String): GenerativeModel = when (modelId) {
        "gemini-3.5-flash-lite" -> flashLiteModel
        "gemini-3.8-flash" -> flash38Model
        else -> hydrogenModel
    }

    suspend fun transcribePage(
        modelId: String,
        jpegBytes: ByteArray,
        prompt: String = OcrConstants.OCR_PROMPT
    ): GeminiOcrResult = withContext(Dispatchers.IO) {
        val decodedBitmap: Bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: return@withContext GeminiOcrResult.ApiError(
                code = -1,
                message = "صفحہ تصویر پڑھنے میں خرابی",
                retryable = false
            )
        try {
            val promptContent = content {
                image(decodedBitmap)
                text(prompt)
            }

            val primary = resolvePrimaryModel(modelId)
            val useFallback = primary !== flashLiteModel

            val rawText = if (useFallback) {
                runWithFallback(primary = primary, fallback = flashLiteModel) { model ->
                    collectStreamText(model, promptContent)
                }
            } else {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    collectStreamText(primary, promptContent)
                }
            }

            val text = OcrConstants.normalizeRtlExtraction(rawText)
            if (text.isBlank()) {
                GeminiOcrResult.EmptyResponse
            } else {
                GeminiOcrResult.Success(text)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "OCR timed out after fallback attempt", e)
            GeminiOcrResult.NetworkError("درخواست کا وقت ختم ہو گیا۔ دوبارہ کوشش کریں۔")
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            Log.w(TAG, "Rate limit / quota reached", e)
            GeminiOcrResult.RateLimited(
                retryAfterSeconds = DEFAULT_RATE_LIMIT_WAIT_SEC,
                message = e.localizedMessage ?: "API حد پوری ہو گئی"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI OCR failed", e)
            val msg = e.localizedMessage ?: e.message.orEmpty().ifBlank { "نامعلوم خرابی" }
            val lower = msg.lowercase()
            when {
                "app check" in lower || "403" in lower || "401" in lower -> {
                    GeminiOcrResult.ApiError(403, msg, retryable = false)
                }
                e is java.io.IOException -> {
                    GeminiOcrResult.NetworkError(msg)
                }
                isRateLimitMessage(lower) -> {
                    GeminiOcrResult.RateLimited(
                        retryAfterSeconds = DEFAULT_RATE_LIMIT_WAIT_SEC,
                        message = msg
                    )
                }
                isTransientAiFailure(e) -> {
                    GeminiOcrResult.ApiError(503, msg, retryable = true)
                }
                else -> {
                    GeminiOcrResult.ApiError(-1, msg, retryable = false)
                }
            }
        } finally {
            if (!decodedBitmap.isRecycled) {
                decodedBitmap.recycle()
            }
        }
    }

    suspend fun testConnection(modelId: String): ModelsFetchResult = withContext(Dispatchers.IO) {
        try {
            val primary = resolvePrimaryModel(modelId)
            val resolvedPrimaryName = if (primary === flashLiteModel) {
                OcrConstants.FALLBACK_MODEL
            } else {
                modelId
            }

            val pingResult = if (primary !== flashLiteModel) {
                var usedModel = resolvedPrimaryName
                val text = try {
                    withTimeout(PING_PRIMARY_TIMEOUT_MS) {
                        readFirstNonEmptyChunk(primary, "Reply with OK only.")
                    }
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    Log.w(TAG, "Primary model ($resolvedPrimaryName) timed out after ${PING_PRIMARY_TIMEOUT_MS}ms during connection test; falling back to ${OcrConstants.FALLBACK_MODEL}", e)
                    usedModel = OcrConstants.FALLBACK_MODEL
                    withTimeout(FALLBACK_TIMEOUT_MS) {
                        readFirstNonEmptyChunk(flashLiteModel, "Reply with OK only.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!isTransientAiFailure(e)) {
                        throw e
                    }
                    Log.w(TAG, "Primary model ($resolvedPrimaryName) hit transient error during connection test; falling back to ${OcrConstants.FALLBACK_MODEL}", e)
                    usedModel = OcrConstants.FALLBACK_MODEL
                    withTimeout(FALLBACK_TIMEOUT_MS) {
                        readFirstNonEmptyChunk(flashLiteModel, "Reply with OK only.")
                    }
                }
                usedModel to text
            } else {
                val text = withTimeout(FALLBACK_TIMEOUT_MS) {
                    readFirstNonEmptyChunk(flashLiteModel, "Reply with OK only.")
                }
                OcrConstants.FALLBACK_MODEL to text
            }

            val (usedModel, reply) = pingResult
            if (reply.isNotBlank()) {
                ModelsFetchResult.Success(
                    models = OcrConstants.FIREBASE_SUPPORTED_MODELS.map { it.id },
                    connectedModelId = usedModel
                )
            } else {
                ModelsFetchResult.Error("جیمنائی سے خالی جواب موصول ہوا")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Connection test timed out after fallback attempt", e)
            ModelsFetchResult.Error("کنکشن کا وقت ختم ہو گیا۔ دوبارہ کوشش کریں یا تیز ماڈل (gemini-3.5-flash-lite) منتخب کریں۔")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Connection test failed", e)
            ModelsFetchResult.Error(e.localizedMessage ?: "کنکشن ناکام")
        }
    }

    private suspend fun readFirstNonEmptyChunk(
        model: GenerativeModel,
        prompt: String
    ): String {
        val buf = StringBuilder()
        var found = false
        try {
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buf.append(delta)
                    found = true
                    throw FirstChunkReceivedException()
                }
            }
        } catch (_: FirstChunkReceivedException) {
            // Stop collecting once Gemini emits a real response chunk
        }
        return if (found) buf.toString() else ""
    }

    private class FirstChunkReceivedException : Exception()

    private suspend fun collectStreamText(
        model: GenerativeModel,
        promptContent: com.google.firebase.ai.type.Content
    ): String {
        val accumulated = StringBuilder()
        model.generateContentStream(promptContent).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                accumulated.append(delta)
            }
        }
        return accumulated.toString()
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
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

    private fun isRateLimitMessage(lower: String): Boolean {
        return "429" in lower ||
            "resource exhausted" in lower ||
            "resource_exhausted" in lower ||
            "quota" in lower ||
            "rate limit" in lower ||
            "too many requests" in lower
    }

    companion object {
        private const val DEFAULT_RATE_LIMIT_WAIT_SEC = 25
    }
}
