package com.example.domain

import android.content.Context
import com.example.data.local.CrashLogStore
import com.example.data.local.DocumentStatus
import com.example.data.local.OcrRepository
import com.example.data.local.PageStatus
import com.example.data.local.SecureSettingsStore
import com.example.data.remote.FirebaseGeminiOcrClient
import com.example.data.remote.GeminiOcrClient
import com.example.data.remote.GeminiOcrResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ProcessorState(
    val activeDocumentId: Long? = null,
    val isRunning: Boolean = false,
    val currentPageNumber: Int = 0,
    val totalPages: Int = 0,
    val currentAttempt: Int = 0,
    val maxAttempts: Int = 3,
    val rateLimitSecondsRemaining: Int = 0,
    val statusNoticeUr: String? = null,
    val errorBannerUr: String? = null
)

/**
 * Orchestrates sequential page-by-page OCR processing.
 * Guarantees: saves after each page, resumes from incomplete pages after interruption,
 * waits with live countdown on HTTP 429 rate limits, retries transient errors, and never silently skips a page.
 */
class OcrProcessor(
    private val appContext: Context,
    private val repository: OcrRepository,
    private val pdfRenderer: PdfPageRenderer,
    private val firebaseGeminiClient: FirebaseGeminiOcrClient,
    private val geminiClient: GeminiOcrClient,
    private val settingsStore: SecureSettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(ProcessorState())
    val state: StateFlow<ProcessorState> = _state.asStateFlow()

    fun startOrResume(docId: Long, includeFailed: Boolean = true) {
        if (_state.value.isRunning && _state.value.activeDocumentId == docId) return
        stopCurrentJob()

        activeJob = scope.launch {
            try {
                runQueue(docId = docId, onlyPageNumber = null, includeFailed = includeFailed)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (t is OutOfMemoryError) System.gc()
                CrashLogStore.recordError(appContext, "OcrProcessor.startOrResume(doc=$docId)", t)
                runCatching {
                    repository.syncDocumentCounters(docId, overrideStatus = DocumentStatus.PAUSED, lastError = t.message)
                }
                _state.value = ProcessorState(
                    activeDocumentId = docId,
                    isRunning = false,
                    errorBannerUr = if (t is OutOfMemoryError) {
                        "صفحہ پروسیس کرنے کے لیے میموری کم پڑ گئی۔ ایپ بند کیے بغیر دوبارہ کوشش کریں یا چھوٹی PDF استعمال کریں۔"
                    } else {
                        "OCR شروع کرنے میں خرابی: ${t.localizedMessage ?: t.javaClass.simpleName}"
                    }
                )
            }
        }
    }

    fun retrySinglePage(docId: Long, pageNumber: Int) {
        stopCurrentJob()
        activeJob = scope.launch {
            try {
                runQueue(docId = docId, onlyPageNumber = pageNumber, includeFailed = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (t is OutOfMemoryError) System.gc()
                CrashLogStore.recordError(appContext, "OcrProcessor.retrySinglePage(doc=$docId,p=$pageNumber)", t)
                runCatching {
                    repository.syncDocumentCounters(docId, overrideStatus = DocumentStatus.PAUSED, lastError = t.message)
                }
                _state.value = ProcessorState(
                    activeDocumentId = docId,
                    isRunning = false,
                    errorBannerUr = if (t is OutOfMemoryError) {
                        "صفحہ $pageNumber کے لیے میموری کم پڑ گئی۔ دوبارہ کوشش کریں۔"
                    } else {
                        "صفحہ $pageNumber پروسیس کرنے میں خرابی: ${t.localizedMessage ?: t.javaClass.simpleName}"
                    }
                )
            }
        }
    }

    fun pause() {
        val activeId = _state.value.activeDocumentId
        stopCurrentJob()
        if (activeId != null) {
            scope.launch {
                repository.syncDocumentCounters(activeId, overrideStatus = DocumentStatus.PAUSED)
            }
        }
    }

    private fun stopCurrentJob() {
        activeJob?.cancel()
        activeJob = null
        _state.value = ProcessorState()
    }

    fun clearErrorBanner() {
        _state.value = _state.value.copy(errorBannerUr = null)
    }

    private suspend fun runQueue(
        docId: Long,
        onlyPageNumber: Int?,
        includeFailed: Boolean
    ) {
        val currentSettings = settingsStore.settings.value
        val useCustomApiKey = currentSettings.useCustomApiKey
        val apiKey = if (useCustomApiKey) settingsStore.getApiKey() else ""
        if (useCustomApiKey && apiKey.isBlank()) {
            _state.value = ProcessorState(
                activeDocumentId = docId,
                isRunning = false,
                errorBannerUr = "براہِ کرم پہلے ترتیبات میں اپنی جیمنائی API کلید درج کریں۔"
            )
            return
        }

        val doc = repository.getDocumentById(docId) ?: return
        val modelId = currentSettings.selectedModel
        val maxRetries = currentSettings.maxRetriesPerPage
        val delayBetweenSec = currentSettings.delayBetweenPagesSec
        val activePrompt = currentSettings.effectiveOcrPrompt

        val pages = repository.getPagesOnce(docId)
        val targets = if (onlyPageNumber != null) {
            pages.filter { it.pageNumber == onlyPageNumber }
        } else {
            pages.filter { page ->
                when (page.pageStatus) {
                    PageStatus.COMPLETED -> false
                    PageStatus.FAILED -> includeFailed
                    PageStatus.PENDING, PageStatus.PROCESSING, PageStatus.RATE_LIMITED -> true
                }
            }
        }

        if (targets.isEmpty()) {
            repository.syncDocumentCounters(docId, modelUsed = modelId)
            _state.value = ProcessorState()
            return
        }

        _state.value = ProcessorState(
            activeDocumentId = docId,
            isRunning = true,
            currentPageNumber = targets.first().pageNumber,
            totalPages = doc.totalPages,
            maxAttempts = maxRetries
        )
        repository.syncDocumentCounters(
            docId = docId,
            overrideStatus = DocumentStatus.PROCESSING,
            lastError = null,
            modelUsed = modelId
        )

        var abortedForAuth = false

        try {
            for ((index, target) in targets.withIndex()) {
                val pageNum = target.pageNumber
                var completedThisPage = false
                var attempts = target.attempts
                var transientAttempts = 0
                var rateLimitWaits = 0

                while (!completedThisPage) {
                    _state.value = ProcessorState(
                        activeDocumentId = docId,
                        isRunning = true,
                        currentPageNumber = pageNum,
                        totalPages = doc.totalPages,
                        currentAttempt = transientAttempts + 1,
                        maxAttempts = maxRetries,
                        rateLimitSecondsRemaining = 0,
                        statusNoticeUr = if (transientAttempts > 0) {
                            "صفحہ $pageNum کی دوبارہ کوشش (${transientAttempts + 1}/$maxRetries)…"
                        } else null
                    )
                    repository.updatePageStatus(docId, pageNum, PageStatus.PROCESSING, null, attempts)

                    val imageResult = pdfRenderer.renderPageToJpegBytes(doc.localPdfPath, pageNum)
                    val jpegBytes = imageResult.getOrNull()
                    if (jpegBytes == null) {
                        val renderErr = imageResult.exceptionOrNull()?.localizedMessage
                            ?: "صفحہ تصویر میں تبدیل نہیں ہو سکا"
                        attempts += 1
                        repository.updatePageStatus(docId, pageNum, PageStatus.FAILED, renderErr, attempts)
                        repository.syncDocumentCounters(
                            docId = docId,
                            overrideStatus = DocumentStatus.PROCESSING,
                            lastError = renderErr,
                            modelUsed = modelId
                        )
                        break
                    }

                    attempts += 1
                    val ocrResult = if (useCustomApiKey) {
                        geminiClient.transcribePage(apiKey, modelId, jpegBytes, activePrompt)
                    } else {
                        firebaseGeminiClient.transcribePage(modelId, jpegBytes, activePrompt)
                    }
                    when (ocrResult) {
                        is GeminiOcrResult.Success -> {
                            repository.savePageResult(docId, pageNum, ocrResult.text, attempts)
                            repository.syncDocumentCounters(
                                docId = docId,
                                overrideStatus = DocumentStatus.PROCESSING,
                                lastError = null,
                                modelUsed = modelId
                            )
                            completedThisPage = true
                        }

                        is GeminiOcrResult.EmptyResponse -> {
                            // Never silently skip: retry up to maxRetries, then mark FAILED explicitly
                            transientAttempts += 1
                            if (transientAttempts >= maxRetries) {
                                val msg = "جیمنائی کی جانب سے خالی جواب موصول ہوا"
                                repository.updatePageStatus(docId, pageNum, PageStatus.FAILED, msg, attempts)
                                repository.syncDocumentCounters(
                                    docId = docId,
                                    overrideStatus = DocumentStatus.PROCESSING,
                                    lastError = msg,
                                    modelUsed = modelId
                                )
                                break
                            }
                            waitWithCountdown(docId, pageNum, doc.totalPages, 3 * transientAttempts, "خالی جواب، دوبارہ کوشش…")
                        }

                        is GeminiOcrResult.RateLimited -> {
                            rateLimitWaits += 1
                            if (rateLimitWaits > MAX_RATE_LIMIT_CYCLES) {
                                val msg = "مسلسل API حد پوری ہوئی: ${ocrResult.message}"
                                repository.updatePageStatus(docId, pageNum, PageStatus.FAILED, msg, attempts)
                                repository.syncDocumentCounters(
                                    docId = docId,
                                    overrideStatus = DocumentStatus.PAUSED,
                                    lastError = msg,
                                    modelUsed = modelId
                                )
                                _state.value = ProcessorState(
                                    activeDocumentId = docId,
                                    isRunning = false,
                                    errorBannerUr = "API کی حد بار بار پوری ہو رہی ہے۔ کچھ دیر بعد «جاری رکھیں» دبائیں۔"
                                )
                                return
                            }
                            val waitSec = ocrResult.retryAfterSeconds.coerceAtLeast(10)
                            repository.updatePageStatus(
                                docId,
                                pageNum,
                                PageStatus.RATE_LIMITED,
                                "API حد پوری، ${waitSec} سیکنڈ انتظار",
                                attempts
                            )
                            repository.syncDocumentCounters(
                                docId = docId,
                                overrideStatus = DocumentStatus.RATE_LIMITED,
                                lastError = ocrResult.message,
                                modelUsed = modelId
                            )
                            waitWithCountdown(
                                docId = docId,
                                pageNum = pageNum,
                                totalPages = doc.totalPages,
                                seconds = waitSec,
                                notice = "API حد پوری ہو گئی۔ $waitSec سیکنڈ بعد دوبارہ کوشش ہوگی…"
                            )
                            repository.syncDocumentCounters(
                                docId = docId,
                                overrideStatus = DocumentStatus.PROCESSING,
                                lastError = null,
                                modelUsed = modelId
                            )
                        }

                        is GeminiOcrResult.Unauthorized -> {
                            val msg = if (useCustomApiKey) {
                                "API کلید غلط یا غیر مجاز ہے: ${ocrResult.message}"
                            } else {
                                "Firebase توثیق (App Check) ناکام: ${ocrResult.message}"
                            }
                            repository.updatePageStatus(docId, pageNum, PageStatus.PENDING, msg, attempts)
                            repository.syncDocumentCounters(
                                docId = docId,
                                overrideStatus = DocumentStatus.PAUSED,
                                lastError = msg,
                                modelUsed = modelId
                            )
                            abortedForAuth = true
                            _state.value = ProcessorState(
                                activeDocumentId = docId,
                                isRunning = false,
                                errorBannerUr = if (useCustomApiKey) {
                                    "API کلید قبول نہیں ہوئی۔ براہِ کرم ترتیبات میں کلید چیک کریں۔"
                                } else {
                                    "Firebase توثیق مکمل نہیں ہو سکی۔ براہِ کرم ترتیبات میں «اپنی ذاتی API کلید استعمال کریں» آن کریں۔"
                                }
                            )
                            return
                        }

                        is GeminiOcrResult.NetworkError -> {
                            transientAttempts += 1
                            if (transientAttempts >= maxRetries) {
                                val msg = "انٹرنیٹ خرابی: ${ocrResult.message}"
                                repository.updatePageStatus(docId, pageNum, PageStatus.FAILED, msg, attempts)
                                repository.syncDocumentCounters(
                                    docId = docId,
                                    overrideStatus = DocumentStatus.PROCESSING,
                                    lastError = msg,
                                    modelUsed = modelId
                                )
                                break
                            }
                            waitWithCountdown(
                                docId = docId,
                                pageNum = pageNum,
                                totalPages = doc.totalPages,
                                seconds = 4 * transientAttempts,
                                notice = "انٹرنیٹ کا مسئلہ، دوبارہ کوشش…"
                            )
                        }

                        is GeminiOcrResult.ApiError -> {
                            if (ocrResult.retryable && transientAttempts + 1 < maxRetries) {
                                transientAttempts += 1
                                waitWithCountdown(
                                    docId = docId,
                                    pageNum = pageNum,
                                    totalPages = doc.totalPages,
                                    seconds = 5 * transientAttempts,
                                    notice = "سرور مصروف ہے، دوبارہ کوشش…"
                                )
                            } else {
                                val msg = ocrResult.message.ifBlank { "HTTP ${ocrResult.code}" }
                                repository.updatePageStatus(docId, pageNum, PageStatus.FAILED, msg, attempts)
                                repository.syncDocumentCounters(
                                    docId = docId,
                                    overrideStatus = DocumentStatus.PROCESSING,
                                    lastError = msg,
                                    modelUsed = modelId
                                )
                                break
                            }
                        }
                    }
                }

                // Gentle delay between pages to respect API rate limits
                if (delayBetweenSec > 0 && index < targets.lastIndex) {
                    delay(delayBetweenSec * 1000L)
                }
            }

            // Final status sync
            repository.syncDocumentCounters(docId, overrideStatus = null, lastError = null, modelUsed = modelId)
        } catch (ce: CancellationException) {
            // Reset currently running page back to PENDING so resume picks it up cleanly
            val curPage = _state.value.currentPageNumber
            if (curPage > 0) {
                val existing = repository.getPagesOnce(docId).firstOrNull { it.pageNumber == curPage }
                if (existing != null &&
                    (existing.pageStatus == PageStatus.PROCESSING || existing.pageStatus == PageStatus.RATE_LIMITED)
                ) {
                    repository.updatePageStatus(docId, curPage, PageStatus.PENDING, null, existing.attempts)
                }
            }
            if (!abortedForAuth) {
                repository.syncDocumentCounters(docId, overrideStatus = DocumentStatus.PAUSED)
            }
            throw ce
        } finally {
            if (!abortedForAuth && _state.value.errorBannerUr == null) {
                _state.value = ProcessorState()
            }
        }
    }

    private suspend fun waitWithCountdown(
        docId: Long,
        pageNum: Int,
        totalPages: Int,
        seconds: Int,
        notice: String
    ) {
        for (remaining in seconds downTo 1) {
            _state.value = _state.value.copy(
                activeDocumentId = docId,
                isRunning = true,
                currentPageNumber = pageNum,
                totalPages = totalPages,
                rateLimitSecondsRemaining = remaining,
                statusNoticeUr = notice
            )
            delay(1000L)
        }
        _state.value = _state.value.copy(rateLimitSecondsRemaining = 0, statusNoticeUr = null)
    }

    companion object {
        private const val MAX_RATE_LIMIT_CYCLES = 6
    }
}
