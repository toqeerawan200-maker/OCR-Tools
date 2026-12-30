package com.example.data.remote

import android.util.Base64
import com.example.data.local.OcrConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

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

class GeminiOcrClient {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun transcribePage(
        apiKey: String,
        modelId: String,
        jpegBytes: ByteArray,
        prompt: String = OcrConstants.OCR_PROMPT
    ): GeminiOcrResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext GeminiOcrResult.Unauthorized("API کلید درج نہیں کی گئی")
        }
        val cleanModel = modelId.trim().removePrefix("models/").ifBlank { OcrConstants.DEFAULT_MODEL }
        val url = "$BASE_URL/models/$cleanModel:generateContent"

        val base64Image = try {
            Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        } catch (oom: OutOfMemoryError) {
            System.gc()
            return@withContext GeminiOcrResult.ApiError(-2, "صفحہ بھیجنے کے لیے میموری کم پڑ گئی", retryable = false)
        } catch (t: Throwable) {
            return@withContext GeminiOcrResult.ApiError(-1, t.localizedMessage ?: "تصویر تیار کرنے میں خرابی", retryable = false)
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("text", prompt))
                            .put(
                                JSONObject().put(
                                    "inline_data",
                                    JSONObject()
                                        .put("mime_type", "image/jpeg")
                                        .put("data", base64Image)
                                )
                            )
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("topP", 0.95)
                    .put("responseMimeType", "text/plain")
            )
        }

        // Send API key via header instead of query string to avoid leaking it in URLs/logs
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()

                if (response.isSuccessful) {
                    val extracted = parseGeneratedText(bodyString)
                        ?.let { OcrConstants.normalizeRtlExtraction(it) }
                    if (!extracted.isNullOrBlank()) {
                        return@withContext GeminiOcrResult.Success(extracted)
                    }
                    val blockReason = parseBlockReason(bodyString)
                    return@withContext if (!blockReason.isNullOrBlank()) {
                        GeminiOcrResult.ApiError(
                            code = 422,
                            message = "مواد حفاظتی پالیسی کے تحت روک دیا گیا: $blockReason",
                            retryable = false
                        )
                    } else {
                        GeminiOcrResult.EmptyResponse
                    }
                }

                val errorMsg = parseErrorMessage(bodyString).ifBlank { "HTTP ${response.code}" }
                when (response.code) {
                    429 -> {
                        val headerRetry = response.header("Retry-After")?.toIntOrNull()
                        val bodyRetry = parseRetryDelaySeconds(bodyString)
                        val waitSeconds = (headerRetry ?: bodyRetry ?: DEFAULT_RATE_LIMIT_WAIT_SEC)
                            .coerceIn(5, 120)
                        GeminiOcrResult.RateLimited(waitSeconds, errorMsg)
                    }
                    401, 403 -> GeminiOcrResult.Unauthorized(errorMsg)
                    500, 502, 503, 504 -> GeminiOcrResult.ApiError(response.code, errorMsg, retryable = true)
                    else -> {
                        val isQuota = errorMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                            errorMsg.contains("quota", ignoreCase = true) ||
                            errorMsg.contains("rate limit", ignoreCase = true)
                        if (isQuota) {
                            val waitSeconds = (parseRetryDelaySeconds(bodyString) ?: DEFAULT_RATE_LIMIT_WAIT_SEC)
                                .coerceIn(5, 120)
                            GeminiOcrResult.RateLimited(waitSeconds, errorMsg)
                        } else {
                            GeminiOcrResult.ApiError(response.code, errorMsg, retryable = false)
                        }
                    }
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: IOException) {
            GeminiOcrResult.NetworkError(e.localizedMessage ?: "انٹرنیٹ رابطہ منقطع ہو گیا")
        } catch (oom: OutOfMemoryError) {
            System.gc()
            GeminiOcrResult.ApiError(-2, "صفحہ پروسیس کرنے کے لیے میموری کم پڑ گئی", retryable = false)
        } catch (t: Throwable) {
            GeminiOcrResult.ApiError(-1, t.localizedMessage ?: "نامعلوم خرابی: ${t.javaClass.simpleName}", retryable = false)
        }
    }

    suspend fun fetchAvailableModels(apiKey: String): ModelsFetchResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext ModelsFetchResult.Error("پہلے API کلید درج کریں")
        }

        val request = Request.Builder()
            .url("$BASE_URL/models")
            .addHeader("x-goog-api-key", cleanKey)
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = parseErrorMessage(body).ifBlank { "HTTP ${response.code}" }
                    return@withContext ModelsFetchResult.Error(msg)
                }

                val json = JSONObject(body)
                val arr = json.optJSONArray("models") ?: return@withContext ModelsFetchResult.Success(emptyList())
                val models = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val rawName = item.optString("name").removePrefix("models/")
                    val methods = item.optJSONArray("supportedGenerationMethods")
                    var supportsGenerate = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") {
                                supportsGenerate = true
                                break
                            }
                        }
                    }
                    val excluded = rawName.contains("embedding", ignoreCase = true) ||
                        rawName.contains("tts", ignoreCase = true) ||
                        rawName.contains("imagen", ignoreCase = true) ||
                        rawName.contains("aqa", ignoreCase = true) ||
                        rawName.contains("audio", ignoreCase = true) ||
                        rawName.contains("veo", ignoreCase = true)
                    if (supportsGenerate && rawName.startsWith("gemini") && !excluded) {
                        models.add(rawName)
                    }
                }
                ModelsFetchResult.Success(models.distinct().sortedDescending())
            }
        } catch (e: IOException) {
            ModelsFetchResult.Error(e.localizedMessage ?: "انٹرنیٹ رابطے میں خرابی")
        } catch (e: Exception) {
            ModelsFetchResult.Error(e.localizedMessage ?: "ماڈلز حاصل کرنے میں خرابی")
        }
    }

    private fun parseGeneratedText(body: String): String? {
        return runCatching {
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates") ?: return@runCatching null
            if (candidates.length() == 0) return@runCatching null
            val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return@runCatching null
            val parts = content.optJSONArray("parts") ?: return@runCatching null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val text = part.optString("text", "")
                if (text.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(text)
                }
            }
            if (sb.isEmpty()) null else sb.toString()
        }.getOrNull()
    }

    private fun parseBlockReason(body: String): String? {
        return runCatching {
            val root = JSONObject(body)
            val promptReason = root.optJSONObject("promptFeedback")
                ?.optString("blockReason")
                ?.takeIf { it.isNotBlank() }
            if (promptReason != null) return@runCatching promptReason
            val candidateFinish = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optString("finishReason")
                ?.takeIf { it == "SAFETY" || it == "RECITATION" || it == "PROHIBITED_CONTENT" }
            candidateFinish
        }.getOrNull()
    }

    private fun parseErrorMessage(body: String): String {
        return runCatching {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
    }

    private fun parseRetryDelaySeconds(body: String): Int? {
        return runCatching {
            val root = JSONObject(body)
            val details = root.optJSONObject("error")?.optJSONArray("details") ?: return@runCatching null
            for (i in 0 until details.length()) {
                val detail = details.optJSONObject(i) ?: continue
                val delayStr = detail.optString("retryDelay", "")
                if (delayStr.endsWith("s")) {
                    val seconds = delayStr.removeSuffix("s").trim().toDoubleOrNull()
                    if (seconds != null && seconds > 0) {
                        return@runCatching kotlin.math.ceil(seconds).toInt()
                    }
                }
            }
            null
        }.getOrNull()
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val DEFAULT_RATE_LIMIT_WAIT_SEC = 25
    }
}
