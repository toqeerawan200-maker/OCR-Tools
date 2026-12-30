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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException

sealed class GeminiOcrResult {
    data class Success(val text: String) : GeminiOcrResult()
    data class RateLimited(val retryAfterSeconds: Int, val message: String) : GeminiOcrResult()
    data class Unauthorized(val message: String) : GeminiOcrResult()
    data class NetworkError(val message: String) : GeminiOcrResult()
    data class ApiError(val code: Int, val message: String, val retryable: Boolean) : GeminiOcrResult()
    data object EmptyResponse : GeminiOcrResult()
}

sealed class ModelsFetchResult {
    data class Success(
        val models: List<String>,
        val connectedModelId: String? = null
    ) : ModelsFetchResult()
    data class Error(val message: String) : ModelsFetchResult()
}

/**
 * Keyless Gemini OCR client backed by Firebase AI Logic (`Firebase.ai`) and App Check.
 * Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) by default with automatic split-timeout failover
 * to `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) on transient errors.
 */
class FirebaseGeminiOcrClient {

    private val modelCache = mutableMapOf<String, GenerativeModel>()

    private val defaultPrimaryModel: GenerativeModel by lazy {
        createModel(OcrConstants.FIREBASE_DEFAULT_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        createModel(OcrConstants.FIREBASE_FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.0f
                topP = 0.95f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun thinkingLevelFor(modelId: String): ThinkingLevel = when (modelId) {
        OcrConstants.FIREBASE_FALLBACK_MODEL -> ThinkingLevel.MINIMAL
        // gemini-4-hydrogen and gemini-3.8-flash reject MINIMAL with HTTP 400
        else -> ThinkingLevel.LOW
    }

    private fun resolveModel(requestedModelId: String): Pair<String, GenerativeModel> {
        val clean = requestedModelId.trim().removePrefix("models/")
        val validModelId = if (clean in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS) {
            clean
        } else {
            OcrConstants.FIREBASE_DEFAULT_MODEL
        }
        val model = when (validModelId) {
            OcrConstants.FIREBASE_DEFAULT_MODEL -> defaultPrimaryModel
            OcrConstants.FIREBASE_FALLBACK_MODEL -> fallbackModel
            else -> synchronized(modelCache) {
                modelCache.getOrPut(validModelId) {
                    createModel(validModelId, thinkingLevelFor(validModelId))
                }
            }
        }
        return validModelId to model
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

    private suspend fun <T> runWithFallback(
        primaryId: String,
        primary: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): Pair<String, T> {
        try {
            val result = withTimeout(primaryTimeoutMs) { block(primary) }
            return primaryId to result
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (primaryId == OcrConstants.FIREBASE_FALLBACK_MODEL) throw e
            Log.w(TAG, "Primary model $primaryId timed out after ${primaryTimeoutMs}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (primaryId == OcrConstants.FIREBASE_FALLBACK_MODEL || !isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $primaryId hit transient error; failing over", e)
        }
        val fallbackResult = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
        return OcrConstants.FIREBASE_FALLBACK_MODEL to fallbackResult
    }

    private fun decodeBitmapSafely(jpegBytes: ByteArray): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
        } catch (_: OutOfMemoryError) {
            System.gc()
            try {
                BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    inSampleSize = 2
                }.let { fallbackOpts ->
                    BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, fallbackOpts)
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun transcribePage(
        modelId: String,
        jpegBytes: ByteArray,
        prompt: String = OcrConstants.OCR_PROMPT
    ): GeminiOcrResult = withContext(Dispatchers.IO) {
        val decodedBitmap: Bitmap = decodeBitmapSafely(jpegBytes)
            ?: return@withContext GeminiOcrResult.ApiError(
                code = -1,
                message = "صفحے کی تصویر پڑھنے میں خرابی پیش آئی یا میموری کم پڑ گئی",
                retryable = false
            )

        try {
            val (primaryId, primaryModel) = resolveModel(modelId)
            val inputContent = content {
                text(prompt)
                image(decodedBitmap)
            }

            val (_, rawText) = runWithFallback(primaryId, primaryModel) { model ->
                val accumulated = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                    }
                }
                accumulated.toString()
            }
            val cleaned = OcrConstants.normalizeRtlExtraction(rawText)
            if (cleaned.isNotBlank()) {
                GeminiOcrResult.Success(cleaned)
            } else {
                GeminiOcrResult.EmptyResponse
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "OCR timed out after fallback attempt", e)
            GeminiOcrResult.NetworkError("درخواست کا وقت ختم ہو گیا۔ براہِ کرم دوبارہ کوشش کریں۔")
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            Log.w(TAG, "Quota exceeded during Firebase OCR", e)
            GeminiOcrResult.RateLimited(
                retryAfterSeconds = DEFAULT_RATE_LIMIT_WAIT_SEC,
                message = e.localizedMessage ?: "API حد پوری ہو گئی"
            )
        } catch (e: IOException) {
            Log.w(TAG, "Network IO error during Firebase OCR", e)
            GeminiOcrResult.NetworkError(e.localizedMessage ?: "انٹرنیٹ رابطہ منقطع ہو گیا")
        } catch (oom: OutOfMemoryError) {
            System.gc()
            Log.e(TAG, "OutOfMemoryError during Firebase OCR", oom)
            GeminiOcrResult.ApiError(-2, "صفحہ پروسیس کرنے کے لیے میموری کم پڑ گئی", retryable = false)
        } catch (t: Throwable) {
            Log.e(TAG, "Firebase OCR failed", t)
            val msg = t.localizedMessage ?: t.message.orEmpty()
            val lower = msg.lowercase()
            when {
                "app check" in lower || "403" in lower || "401" in lower -> {
                    GeminiOcrResult.Unauthorized(
                        msg.ifBlank { "Firebase App Check توثیق مکمل نہیں ہو سکی۔ براہِ کرم دوبارہ کوشش کریں۔" }
                    )
                }
                "429" in lower || "resource_exhausted" in lower || "quota" in lower -> {
                    GeminiOcrResult.RateLimited(DEFAULT_RATE_LIMIT_WAIT_SEC, msg)
                }
                t is Exception && isTransientAiFailure(t) -> {
                    GeminiOcrResult.ApiError(503, msg.ifBlank { "سرور عارضی طور پر مصروف ہے" }, retryable = true)
                }
                else -> {
                    GeminiOcrResult.ApiError(-1, msg.ifBlank { "نامعلوم خرابی: ${t.javaClass.simpleName}" }, retryable = false)
                }
            }
        } finally {
            if (!decodedBitmap.isRecycled) {
                decodedBitmap.recycle()
            }
        }
    }

    suspend fun testConnection(requestedModelId: String): ModelsFetchResult = withContext(Dispatchers.IO) {
        val (primaryId, primaryModel) = resolveModel(requestedModelId)
        try {
            val (respondingModel, reply) = runWithFallback(
                primaryId = primaryId,
                primary = primaryModel,
                primaryTimeoutMs = PING_PRIMARY_TIMEOUT_MS
            ) { model ->
                // Return as soon as the first non-empty text chunk arrives to avoid slow full-stream waits
                model.generateContentStream("Reply with OK only.")
                    .mapNotNull { chunk -> chunk.text?.takeIf { it.isNotBlank() } }
                    .firstOrNull()
                    .orEmpty()
            }
            if (reply.isNotBlank()) {
                ModelsFetchResult.Success(
                    models = OcrConstants.FIREBASE_SUPPORTED_MODELS.map { it.id },
                    connectedModelId = respondingModel
                )
            } else {
                ModelsFetchResult.Error("جیمنائی کی جانب سے خالی جواب موصول ہوا")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Connection test timed out after fallback", e)
            ModelsFetchResult.Error("کنکشن کا وقت ختم ہو گیا۔ انٹرنیٹ چیک کریں اور دوبارہ کوشش کریں۔")
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Network IO error during Firebase connection test", e)
            ModelsFetchResult.Error(e.localizedMessage ?: "انٹرنیٹ رابطے میں خرابی")
        } catch (e: Exception) {
            Log.e(TAG, "Firebase connection test failed", e)
            ModelsFetchResult.Error(e.localizedMessage ?: "کنکشن ناکام")
        }
    }

    companion object {
        private const val TAG = "FirebaseGeminiOcr"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val PING_PRIMARY_TIMEOUT_MS = 15_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val DEFAULT_RATE_LIMIT_WAIT_SEC = 20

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
            "deadline exceeded"
        )
    }
}
