package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.DocumentEntity
import com.example.data.local.EditorFont
import com.example.data.local.ExportFormat
import com.example.data.local.OcrLanguage
import com.example.data.local.PageEntity
import com.example.data.local.SettingsState
import com.example.data.remote.CloudDocument
import com.example.data.remote.ModelsFetchResult
import com.example.domain.PdfImportResult
import com.example.domain.ProcessorState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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

sealed interface CloudSyncUiState {
    data object Loading : CloudSyncUiState
    data class Synced(val count: Int) : CloudSyncUiState
    data class Error(val message: String) : CloudSyncUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel @JvmOverloads constructor(application: Application) : AndroidViewModel(application) {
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

    val cloudSyncState: StateFlow<CloudSyncUiState> = repository.observeCloudDocuments()
        .map<List<CloudDocument>, CloudSyncUiState> { CloudSyncUiState.Synced(it.size) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(CloudSyncUiState.Error(rootError.message ?: "کلاؤڈ مطابقت میں خرابی"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = CloudSyncUiState.Loading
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
            repository.resetInterruptedJobs()
        }
    }

    fun navigateToLibrary() {
        _currentScreen.value = AppScreen.Library
    }

    fun navigateToSettings() {
        _connectionTestState.value = ConnectionTestState()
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
                        ocrProcessor.startOrResume(docId, includeFailed = true)
                    } else {
                        _messages.tryEmit(UiMessage.Text("پروسیسنگ کے لیے ترتیبات میں API کلید درج کریں۔"))
                    }
                }
                PdfImportResult.PasswordProtected -> {
                    _isImporting.value = false
                    _messages.tryEmit(UiMessage.Text("یہ پی ڈی ایف پاس ورڈ سے محفوظ ہے اور اسے نہیں کھولا جا سکا"))
                }
                PdfImportResult.EmptyPdf -> {
                    _isImporting.value = false
                    _messages.tryEmit(UiMessage.Text("منتخب پی ڈی ایف میں کوئی صفحہ نہیں ملا"))
                }
                is PdfImportResult.Error -> {
                    _isImporting.value = false
                    _messages.tryEmit(UiMessage.Text("پی ڈی ایف کھولنے میں خرابی: ${result.message}"))
                }
            }
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            if (processorState.value.activeDocumentId == doc.id) {
                ocrProcessor.pause()
            }
            repository.deleteDocument(doc)
            if (_selectedDocId.value == doc.id) {
                _selectedDocId.value = null
                _currentScreen.value = AppScreen.Library
            }
            _messages.tryEmit(UiMessage.Text("دستاویز حذف کر دی گئی"))
        }
    }

    fun startOrResumeProcessing(docId: Long, retryFailed: Boolean = true) {
        if (!settings.value.isReadyForOcr) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم پہلے ترتیبات میں اپنی جیمنائی API کلید درج کریں۔"))
            navigateToSettings()
            return
        }
        ocrProcessor.startOrResume(docId, includeFailed = retryFailed)
    }

    fun pauseProcessing() {
        ocrProcessor.pause()
    }

    fun retrySinglePage(docId: Long, pageNumber: Int) {
        if (!settings.value.isReadyForOcr) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم پہلے ترتیبات میں اپنی جیمنائی API کلید درج کریں۔"))
            navigateToSettings()
            return
        }
        ocrProcessor.retrySinglePage(docId, pageNumber)
    }

    fun clearProcessorError() {
        ocrProcessor.clearErrorBanner()
    }

    fun savePageText(docId: Long, pageNumber: Int, newText: String) {
        viewModelScope.launch {
            repository.updatePageText(docId, pageNumber, newText)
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
            _isExporting.value = false
            result.onSuccess {
                _messages.tryEmit(UiMessage.Text("فائل کامیابی سے محفوظ ہو گئی (${req.format.extension.uppercase()})"))
            }.onFailure { err ->
                _messages.tryEmit(UiMessage.Text("ایکسپورٹ میں خرابی: ${err.localizedMessage ?: "نامعلوم"}"))
            }
        }
    }

    // Settings actions
    fun setUseCustomApiKey(enabled: Boolean) {
        settingsStore.setUseCustomApiKey(enabled)
        _connectionTestState.value = ConnectionTestState()
    }

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            _messages.tryEmit(UiMessage.Text("براہِ کرم درست API کلید درج کریں"))
            return
        }
        settingsStore.saveApiKey(trimmed)
        _connectionTestState.value = ConnectionTestState()
        _messages.tryEmit(UiMessage.Text("API کلید محفوظ طریقے سے محفوظ کر لی گئی"))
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
        val currentSettings = settings.value
        if (!currentSettings.useCustomApiKey) {
            viewModelScope.launch {
                _connectionTestState.value = ConnectionTestState(isTesting = true)
                when (val res = firebaseGeminiClient.testConnection(currentSettings.selectedModel)) {
                    is ModelsFetchResult.Success -> {
                        val respondingModel = res.connectedModelId ?: currentSettings.selectedModel
                        val msg = if (respondingModel != currentSettings.selectedModel) {
                            "فائر بیس جیمنائی کنکشن کامیاب! (متبادل تیز ماڈل: $respondingModel)"
                        } else {
                            "فائر بیس جیمنائی کنکشن کامیاب! ($respondingModel)"
                        }
                        _connectionTestState.value = ConnectionTestState(
                            isTesting = false,
                            successMessage = msg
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

    fun prepareForSignOut() {
        ocrProcessor.pause()
        _selectedDocId.value = null
        _currentScreen.value = AppScreen.Library
    }
}
