package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.ExportFormat
import com.example.ui.AppScreen
import com.example.ui.MainViewModel
import com.example.ui.UiMessage
import com.example.ui.screens.DocumentEditorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MatnNigarTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            MatnNigarTheme {
                MatnNigarApp()
            }
        }
    }
}

@Composable
private fun MatnNigarApp(viewModel: MainViewModel = viewModel()) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val activeDocument by viewModel.activeDocument.collectAsStateWithLifecycle()
    val activePages by viewModel.activePages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val processorState by viewModel.processorState.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val connectionTestState by viewModel.connectionTestState.collectAsStateWithLifecycle()
    val importErrorDialog by viewModel.importErrorDialog.collectAsStateWithLifecycle()
    val crashLogText by viewModel.crashLogText.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.action_copied)

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            when (msg) {
                is UiMessage.Text -> snackbarHostState.showSnackbar(msg.text)
            }
        }
    }

    // Zero-permission SAF PDF picker
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                viewModel.importPdf(uri)
            } catch (t: Throwable) {
                viewModel.reportUiError("MainActivity.pdfPickerResult", t)
            }
        }
    }

    // SAF exporters with exact MIME types for TXT, DOCX, EPUB
    val txtExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.TXT.mimeType)
    ) { uri ->
        if (uri != null) {
            try {
                viewModel.executePendingExport(uri)
            } catch (t: Throwable) {
                viewModel.reportUiError("MainActivity.txtExport", t)
            }
        }
    }
    val docxExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.DOCX.mimeType)
    ) { uri ->
        if (uri != null) {
            try {
                viewModel.executePendingExport(uri)
            } catch (t: Throwable) {
                viewModel.reportUiError("MainActivity.docxExport", t)
            }
        }
    }
    val epubExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.EPUB.mimeType)
    ) { uri ->
        if (uri != null) {
            try {
                viewModel.executePendingExport(uri)
            } catch (t: Throwable) {
                viewModel.reportUiError("MainActivity.epubExport", t)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = currentScreen,
            label = "app_screen_transition"
        ) { screen ->
            when (screen) {
                is AppScreen.Library -> {
                    LibraryScreen(
                        documents = documents,
                        settings = settings,
                        processorState = processorState,
                        isImporting = isImporting,
                        isExporting = isExporting,
                        onPickPdf = {
                            try {
                                pdfPickerLauncher.launch(arrayOf("application/pdf"))
                            } catch (t: Throwable) {
                                viewModel.reportUiError("MainActivity.launchPdfPicker", t)
                            }
                        },
                        onSelectLanguage = { lang -> viewModel.setOcrLanguage(lang) },
                        onToggleDiacritics = { enabled -> viewModel.setPreserveDiacritics(enabled) },
                        onToggleLayout = { enabled -> viewModel.setPreserveLayout(enabled) },
                        onOpenDocument = { docId -> viewModel.openDocument(docId) },
                        onResumeDocument = { docId ->
                            viewModel.openDocument(docId)
                            viewModel.startOrResumeProcessing(docId, retryFailed = true)
                        },
                        onPauseProcessing = { viewModel.pauseProcessing() },
                        onExportDocument = { doc, format, includeMarkers ->
                            val req = viewModel.prepareExport(doc, format, includeMarkers)
                            when (format) {
                                ExportFormat.TXT -> txtExportLauncher.launch(req.suggestedFileName)
                                ExportFormat.DOCX -> docxExportLauncher.launch(req.suggestedFileName)
                                ExportFormat.EPUB -> epubExportLauncher.launch(req.suggestedFileName)
                            }
                        },
                        onDeleteDocument = { doc -> viewModel.deleteDocument(doc) },
                        onOpenSettings = { viewModel.navigateToSettings() }
                    )
                }

                is AppScreen.DocumentEditor -> {
                    DocumentEditorScreen(
                        document = activeDocument,
                        pages = activePages,
                        settings = settings,
                        processorState = processorState,
                        isExporting = isExporting,
                        onBack = { viewModel.navigateToLibrary() },
                        onStartOrResume = { docId, retryFailed ->
                            viewModel.startOrResumeProcessing(docId, retryFailed)
                        },
                        onPause = { viewModel.pauseProcessing() },
                        onRetrySinglePage = { docId, pageNum ->
                            viewModel.retrySinglePage(docId, pageNum)
                        },
                        onSavePageText = { docId, pageNum, text ->
                            viewModel.savePageText(docId, pageNum, text)
                        },
                        onClearError = { viewModel.clearProcessorError() },
                        onExport = { doc, format, includeMarkers ->
                            val req = viewModel.prepareExport(doc, format, includeMarkers)
                            when (format) {
                                ExportFormat.TXT -> txtExportLauncher.launch(req.suggestedFileName)
                                ExportFormat.DOCX -> docxExportLauncher.launch(req.suggestedFileName)
                                ExportFormat.EPUB -> epubExportLauncher.launch(req.suggestedFileName)
                            }
                        },
                        onNotify = { text ->
                            coroutineScope.launch { snackbarHostState.showSnackbar(text) }
                        }
                    )
                }

                is AppScreen.Settings -> {
                    SettingsScreen(
                        settings = settings,
                        maskedKeyPreview = viewModel.getApiKeyMaskedPreview(),
                        connectionTestState = connectionTestState,
                        crashLogText = crashLogText,
                        onBack = { viewModel.navigateToLibrary() },
                        onToggleCustomApiKey = { enabled -> viewModel.setUseCustomApiKey(enabled) },
                        onSaveApiKey = { key -> viewModel.saveApiKey(key) },
                        onClearApiKey = { viewModel.clearApiKey() },
                        onTestConnection = { override -> viewModel.testConnectionAndFetchModels(override) },
                        onSelectModel = { model -> viewModel.selectModel(model) },
                        onSetDelay = { sec -> viewModel.setDelayBetweenPagesSec(sec) },
                        onSetMaxRetries = { retries -> viewModel.setMaxRetriesPerPage(retries) },
                        onSetFont = { font -> viewModel.setEditorFont(font) },
                        onSetTextSize = { size -> viewModel.setEditorTextSizeSp(size) },
                        onRefreshCrashLog = { viewModel.refreshCrashLog() },
                        onClearCrashLog = { viewModel.clearCrashLog() },
                        onNotify = { text ->
                            coroutineScope.launch { snackbarHostState.showSnackbar(text) }
                        }
                    )
                }
            }
        }

        importErrorDialog?.let { errorMsg ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissImportErrorDialog() },
                title = { Text(stringResource(R.string.import_error_dialog_title)) },
                text = { Text(errorMsg) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissImportErrorDialog() }) {
                        Text(stringResource(R.string.action_close))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(errorMsg))
                            coroutineScope.launch { snackbarHostState.showSnackbar(copiedMsg) }
                        }
                    ) {
                        Text(stringResource(R.string.action_copy))
                    }
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
        )
    }
}
