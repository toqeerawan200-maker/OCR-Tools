package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.CrashLogStore
import com.example.data.local.DocumentEntity
import com.example.data.local.EditorFont
import com.example.data.local.ExportFormat
import com.example.data.local.OcrLanguage
import com.example.data.local.PageEntity
import com.example.data.local.SettingsState
import com.example.data.remote.ModelsFetchResult
import com.example.domain.PdfImportResult
import com.example.domain.ProcessorState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AppScreen {
    data object Library : AppScreen
    data class DocumentEditor(val docId: Long) : AppScreen
    data object Settings : AppScreen
}

sealed interface UiMessage {
    data class Text(val text: String) : UiMessage
}

data class PendingExportRequest(
    val documentId: Long,
    val format: ExportFormat,
    val includePageMarkers: Boolean,
    val suggestedFileName: String,
    val language: OcrLanguage = OcrLanguage.AUTO
)

data class ConnectionTestState(
    val isTesting: Boolean = false,
    val successMessage: String? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = AppContainer(application)
    private val repository = container.repository
    private val settingsStore = container.settingsStore
    private val pdfRenderer = container.pdfRenderer
    private val firebaseGeminiClient = container.firebaseGeminiClient
    private val geminiClient = container.geminiClient
    private val exportManager = container.exportManager
    private val ocrProcessor = container.ocrProcessor

    private val _currentScreen = MutableStateFlow<AppScreen>(AppScreen.Library)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _selectedDocId = MutableStateFlow<Long?>(null)

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _connectionTestState = MutableStateFlow(ConnectionTestState())
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    private val _importErrorDialog = MutableStateFlow<String?>(null)
    val importErrorDialog: StateFlow<String?> = _importErrorDialog.asStateFlow()

    private val _crashLogText = MutableStateFlow("")
    val crashLogText: StateFlow<String> = _crashLogText.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    var pendingExport: PendingExportRequest? = null
        private set

    val settings: StateFlow<SettingsState> = settingsStore.settings

    val processorState: StateFlow<ProcessorState> = ocrProcessor.state

    val documents: StateFlow<List<DocumentEntity>> = repository.documents.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val activeDocument: StateFlow<DocumentEntity?> = _selectedDocId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeDocument(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val activePages: StateFlow<List<PageEntity>> = _selectedDocId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observePages(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    init {
        // Recover cleanly from any process kill / interruption during previous OCR session
        viewModelScope.launch {
            runCatching { repository.resetInterruptedJobs() }
        }
        refreshCrashLog()
    }

    fun refreshCrashLog() {
        viewModelScope.launch(Dispatchers.IO) {
            _crashLogText.value = CrashLogStore.readLog(getApplication())
        }
    }

    fun clearCrashLog() {
        viewModelScope.launch(Dispatchers.IO) {
            CrashLogStore.clearLog(getApplication())
            _crashLogText.value = ""
            _messages.tryEmit(UiMessage.Text("کریش لاگ صاف کر دیا گیا"))
        }
    }

    fun dismissImportErrorDialog() {
        _importErrorDialog.value = null
    }

    fun reportUiError(source: String, throwable: Throwable) {
        if (throwable is OutOfMemoryError) System.gc()
        CrashLogStore.recordError(getApplication(), source, throwable)
        refreshCrashLog()
        val msg = throwable.localizedMessage?.takeIf { it.isNotBlank() }
            ?: throwable.javaClass.simpleName
        _importErrorDialog.value = msg
        _messages.tryEmit(UiMessage.Text("خرابی: $msg"))
    }

    fun navigateToLibrary() {
        _currentScreen.value = AppScreen.Library
    }

    fun navigateToSettings() {
        _connectionTestState.value = ConnectionTestState()
        refreshCrashLog()
        _currentScreen.value = AppScreen.Settings
    }

    fun openDocument(docId: Long) {
        _selectedDocId.value = docId
        _currentScreen.value = AppScreen.DocumentEditor(docId)
    }

    fun importPdf(uri: Uri) {
        if (_isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            try {
                when (val result = pdfRenderer.importPdf(uri)) {
                    is PdfImportResult.Success -> {
                        val info = result.info
                        val docId = repository.createDocumentWithPages(
                            title = info.title,
                            originalFileName = info.originalFileName,
                            localPdfPath = info.localPath,
                            totalPages = info.pageCount,
                            modelUsed = settings.value.selectedModel
                        )
                        _isImporting.value = false
                        _messages.tryEmit(UiMessage.Text("دستاویز شامل ہو گئی (${info.pageCount} صفحات)"))
                        openDocument(docId)
                        if (settings.value.isReadyForOcr) {
                            try {
                                ocrProcessor.startOrResume(docId, includeFailed = true)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                reportUiError("MainViewModel.startOcrAfterImport", t)
                            }
                        } else {
                            _messages.tryEmit(UiMessage.Text("پروسیسنگ کے لیے ترتیبات میں API کلید درج کریں۔"))
                        }
                    }
                    PdfImportResult.PasswordProtected -> {
                        _isImporting.value = false
                        val msg = "یہ پی ڈی ایف پاس ورڈ سے محفوظ ہے اور اسے نہیں کھولا جا سکا"
                        _importErrorDialog.value = msg
                        _messages.tryEmit(UiMessage.Text(msg))
                    }
                    PdfImportResult.EmptyPdf -> {
                        _isImporting.value = false
                        val msg = "منتخب پی ڈی ایف میں کوئی صفحہ نہیں ملا"
                        _importErrorDialog.value = msg
                        _messages.tryEmit(UiMessage.Text(msg))
                    }
                    is PdfImportResult.Error -> {
                        _isImporting.value = false
                        val msg = "پی ڈی ایف کھولنے میں خرابی: ${result.message}"
                        _importErrorDialog.value = msg
                        _messages.tryEmit(UiMessage.Text(msg))
                        refreshCrashLog()
                    }
                }
            } catch (ce: CancellationException) {
                _isImporting.value = false
                throw ce
            } catch (oom: OutOfMemoryError) {
                _isImporting.value = false
                System.gc()
                CrashLogStore.recordError(getApplication(), "MainViewModel.importPdf(OOM)", oom)
                refreshCrashLog()
                val msg = "پی ڈی ایف امپورٹ کرنے کے لیے میموری کم پڑ گئی۔ چھوٹی فائل منتخب کریں۔"
                _importErrorDialog.value = msg
                _messages.tryEmit(UiMessage.Text(msg))
            } catch (t: Throwable) {
                _isImporting.value = false
                CrashLogStore.recordError(getApplication(), "MainViewModel.importPdf", t)
                refreshCrashLog()
                val detail = t.localizedMessage?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                val msg = "پی ڈی ایف امپورٹ کرنے میں خرابی: $detail"
                _importErrorDialog.value = msg
                _messages.tryEmit(UiMessage.Text(msg))
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            try {
                if (processorState.value.activeDocumentId == doc.id) {
                    ocrProcessor.pause()
                }
                repository.deleteDocument(doc)
                if (_selectedDocId.value == doc.id) {
                    _selectedDocId.value = null
                    _currentScreen.value = AppScreen.Library
                }
                _messages.tryEmit(UiMessage.Text("دستاویز حذف کر دی گئی"))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                reportUiError("MainViewModel.deleteDocument", t)
            }
        }
    }

    fun startOrResumeProcessing(docId: Long, retryFailed: Boolean = true) {
        if (!settings.value.isReadyForOcr) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم پہلے ترتیبات میں اپنی جیمنائی API کلید درج کریں۔"))
            navigateToSettings()
            return
        }
        try {
            ocrProcessor.startOrResume(docId, includeFailed = retryFailed)
        } catch (t: Throwable) {
            reportUiError("MainViewModel.startOrResumeProcessing", t)
        }
    }

    fun pauseProcessing() {
        runCatching { ocrProcessor.pause() }
    }

    fun retrySinglePage(docId: Long, pageNumber: Int) {
        if (!settings.value.isReadyForOcr) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم پہلے ترتیبات میں اپنی جیمنائی API کلید درج کریں۔"))
            navigateToSettings()
            return
        }
        try {
            ocrProcessor.retrySinglePage(docId, pageNumber)
        } catch (t: Throwable) {
            reportUiError("MainViewModel.retrySinglePage", t)
        }
    }

    fun clearProcessorError() {
        ocrProcessor.clearErrorBanner()
    }

    fun savePageText(docId: Long, pageNumber: Int, newText: String) {
        viewModelScope.launch {
            runCatching {
                repository.updatePageText(docId, pageNumber, newText)
            }.onFailure { t ->
                CrashLogStore.recordError(getApplication(), "MainViewModel.savePageText", t)
            }
        }
    }

    fun prepareExport(
        document: DocumentEntity,
        format: ExportFormat,
        includePageMarkers: Boolean
    ): PendingExportRequest {
        val safeBase = document.title
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifBlank { "document" }
        val req = PendingExportRequest(
            documentId = document.id,
            format = format,
            includePageMarkers = includePageMarkers,
            suggestedFileName = "$safeBase.${format.extension}",
            language = settings.value.ocrLanguage
        )
        pendingExport = req
        return req
    }

    fun executePendingExport(targetUri: Uri) {
        val req = pendingExport ?: return
        pendingExport = null
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val doc = repository.getDocumentById(req.documentId)
                if (doc == null) {
                    _isExporting.value = false
                    _messages.tryEmit(UiMessage.Text("دستاویز نہیں ملی"))
                    return@launch
                }
                val pages = repository.getPagesOnce(req.documentId)
                val result = exportManager.export(
                    uri = targetUri,
                    format = req.format,
                    document = doc,
                    pages = pages,
                    includePageMarkers = req.includePageMarkers,
                    language = req.language
                )
                result.onSuccess {
                    _messages.tryEmit(UiMessage.Text("فائل کامیابی سے محفوظ ہو گئی (${req.format.extension.uppercase()})"))
                }.onFailure { err ->
                    refreshCrashLog()
                    _messages.tryEmit(UiMessage.Text("ایکسپورٹ میں خرابی: ${err.localizedMessage ?: "نامعلوم"}"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                reportUiError("MainViewModel.executePendingExport", t)
            } finally {
                _isExporting.value = false
            }
        }
    }

    // Settings actions
    fun setUseCustomApiKey(enabled: Boolean) {
        settingsStore.setUseCustomApiKey(enabled)
        _connectionTestState.value = ConnectionTestState()
        val msg = if (enabled) {
            "ذاتی جیمنائی API کلید (OkHttp) موڈ فعال ہو گیا"
        } else {
            "Firebase AI Logic (بغیر کلید) موڈ فعال ہو گیا"
        }
        _messages.tryEmit(UiMessage.Text(msg))
    }

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم درست API کلید درج کریں"))
            return
        }
        settingsStore.saveApiKey(trimmed)
            .onSuccess {
                _connectionTestState.value = ConnectionTestState()
                _messages.tryEmit(UiMessage.Text("API کلید محفوظ طریقے سے محفوظ کر لی گئی"))
            }
            .onFailure { t ->
                CrashLogStore.recordError(getApplication(), "MainViewModel.saveApiKey", t)
                refreshCrashLog()
                _messages.tryEmit(UiMessage.Text("API کلید محفوظ نہیں ہو سکی: ${t.localizedMessage ?: t.javaClass.simpleName}"))
            }
    }

    fun clearApiKey() {
        settingsStore.clearApiKey()
        _connectionTestState.value = ConnectionTestState()
        _messages.tryEmit(UiMessage.Text("API کلید حذف کر دی گئی"))
    }

    fun getApiKeyMaskedPreview(): String {
        val key = settingsStore.getApiKey()
        if (key.isBlank()) return ""
        return if (key.length > 8) {
            "${key.take(4)}••••••••${key.takeLast(4)}"
        } else {
            "••••••••"
        }
    }

    fun testConnectionAndFetchModels(overrideKey: String? = null) {
        val useCustom = settings.value.useCustomApiKey
        if (!useCustom) {
            viewModelScope.launch {
                _connectionTestState.value = ConnectionTestState(isTesting = true)
                when (val res = firebaseGeminiClient.testConnection(settings.value.selectedModel)) {
                    is ModelsFetchResult.Success -> {
                        val responding = res.connectedModelId ?: settings.value.selectedModel
                        val message = if (responding != settings.value.selectedModel) {
                            "کنکشن کامیاب! متبادل ماڈل دستیاب ہے: $responding"
                        } else {
                            "Firebase AI Logic کنکشن کامیاب ($responding)"
                        }
                        _connectionTestState.value = ConnectionTestState(
                            isTesting = false,
                            successMessage = message
                        )
                    }
                    is ModelsFetchResult.Error -> {
                        _connectionTestState.value = ConnectionTestState(
                            isTesting = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
            return
        }

        val keyToUse = overrideKey?.trim()?.takeIf { it.isNotEmpty() } ?: settingsStore.getApiKey()
        if (keyToUse.isBlank()) {
            _connectionTestState.value = ConnectionTestState(errorMessage = "پہلے API کلید درج کریں")
            return
        }
        viewModelScope.launch {
            _connectionTestState.value = ConnectionTestState(isTesting = true)
            when (val res = geminiClient.fetchAvailableModels(keyToUse)) {
                is ModelsFetchResult.Success -> {
                    settingsStore.saveFetchedModels(res.models)
                    _connectionTestState.value = ConnectionTestState(
                        isTesting = false,
                        successMessage = "کنکشن کامیاب! ${res.models.size} ماڈلز دستیاب ہیں"
                    )
                }
                is ModelsFetchResult.Error -> {
                    _connectionTestState.value = ConnectionTestState(
                        isTesting = false,
                        errorMessage = res.message
                    )
                }
            }
        }
    }

    fun selectModel(modelId: String) {
        val clean = modelId.trim().removePrefix("models/")
        if (clean.isBlank()) return
        settingsStore.setSelectedModel(clean)
        _messages.tryEmit(UiMessage.Text("ماڈل محفوظ ہو گیا: $clean"))
    }

    fun setDelayBetweenPagesSec(seconds: Int) = settingsStore.setDelayBetweenPagesSec(seconds)

    fun setMaxRetriesPerPage(retries: Int) = settingsStore.setMaxRetriesPerPage(retries)

    fun setEditorFont(font: EditorFont) = settingsStore.setEditorFont(font)

    fun setEditorTextSizeSp(size: Int) = settingsStore.setEditorTextSizeSp(size)

    fun setOcrLanguage(language: OcrLanguage) = settingsStore.setOcrLanguage(language)

    fun setPreserveDiacritics(enabled: Boolean) = settingsStore.setPreserveDiacritics(enabled)

    fun setPreserveLayout(enabled: Boolean) = settingsStore.setPreserveLayout(enabled)
}
