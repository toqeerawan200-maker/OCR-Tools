package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.EditorFont
import com.example.data.local.ExportFormat
import com.example.data.local.OcrConstants
import com.example.data.local.PageEntity
import com.example.data.local.PageFilter
import com.example.data.local.PageStatus
import com.example.data.local.SettingsState
import com.example.domain.ProcessorState
import com.example.ui.theme.NotoNaskhArabic
import com.example.ui.theme.NotoNastaliqUrdu
import com.example.ui.theme.SuccessJade
import com.example.ui.theme.SuccessJadeContainer
import com.example.ui.theme.SuccessJadeDark
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import com.example.ui.theme.WarningAmberDark
import kotlinx.coroutines.delay

/**
 * Displays ONLY the extracted, editable RTL text.
 * Never renders or displays any PDF page image or thumbnail in the UI.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentEditorScreen(
    document: DocumentEntity?,
    pages: List<PageEntity>,
    settings: SettingsState,
    processorState: ProcessorState,
    isExporting: Boolean,
    onBack: () -> Unit,
    onStartOrResume: (Long, Boolean) -> Unit,
    onPause: () -> Unit,
    onRetrySinglePage: (Long, Int) -> Unit,
    onSavePageText: (Long, Int, String) -> Unit,
    onClearError: () -> Unit,
    onExport: (DocumentEntity, ExportFormat, Boolean) -> Unit,
    onNotify: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val docId = document?.id
    var showExportDialog by remember { mutableStateOf(false) }
    var viewAllMode by rememberSaveable(docId) { mutableStateOf(false) }
    var selectedPageNumber by rememberSaveable(docId) { mutableIntStateOf(1) }
    var activeFilter by rememberSaveable(docId) { mutableStateOf(PageFilter.ALL) }

    val isActiveJob = docId != null && processorState.isRunning && processorState.activeDocumentId == docId
    val errorForThisDoc = if (docId != null && processorState.activeDocumentId == docId) {
        processorState.errorBannerUr
    } else null

    val filteredPages = remember(pages, activeFilter) {
        when (activeFilter) {
            PageFilter.ALL -> pages
            PageFilter.COMPLETED -> pages.filter { it.pageStatus == PageStatus.COMPLETED }
            PageFilter.PENDING -> pages.filter {
                it.pageStatus == PageStatus.PENDING ||
                    it.pageStatus == PageStatus.PROCESSING ||
                    it.pageStatus == PageStatus.RATE_LIMITED
            }
            PageFilter.FAILED -> pages.filter { it.pageStatus == PageStatus.FAILED }
        }
    }

    LaunchedEffect(docId, pages.size) {
        if (pages.isNotEmpty() && pages.none { it.pageNumber == selectedPageNumber }) {
            selectedPageNumber = pages.first().pageNumber
        }
    }

    val currentPage = remember(pages, selectedPageNumber) {
        pages.firstOrNull { it.pageNumber == selectedPageNumber } ?: pages.firstOrNull()
    }

    val editorFontFamily = remember(settings.editorFont) {
        if (settings.editorFont == EditorFont.NASTALIQ) NotoNastaliqUrdu else NotoNaskhArabic
    }
    val editorLineHeight = remember(settings.editorFont, settings.editorTextSizeSp) {
        val multiplier = if (settings.editorFont == EditorFont.NASTALIQ) 2.25f else 1.85f
        (settings.editorTextSizeSp * multiplier).sp
    }

    val copiedMsg = stringResource(R.string.action_copied)
    val exportEmptyMsg = stringResource(R.string.export_empty_warning)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = document?.title ?: stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            val textToCopy = if (viewAllMode) {
                                pages.filter { it.extractedText.isNotBlank() }
                                    .joinToString("\n\n───\n\n") { "صفحہ ${it.pageNumber}\n${it.extractedText}" }
                            } else {
                                currentPage?.extractedText.orEmpty()
                            }
                            if (textToCopy.isNotBlank()) {
                                clipboard.setText(AnnotatedString(textToCopy))
                                onNotify(copiedMsg)
                            }
                        },
                        modifier = Modifier.testTag("copy_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        enabled = !isExporting && document != null,
                        onClick = {
                            val hasAnyText = pages.any { it.extractedText.isNotBlank() }
                            if (!hasAnyText) {
                                onNotify(exportEmptyMsg)
                            } else {
                                showExportDialog = true
                            }
                        },
                        modifier = Modifier.testTag("export_button")
                    ) {
                        if (isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.FileDownload,
                                contentDescription = stringResource(R.string.action_export),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (document == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .widthIn(max = 780.dp)
                .padding(horizontal = 16.dp)
        ) {
            // Compact progress & processing control panel
            ProgressControlCard(
                document = document,
                processorState = processorState,
                isActiveJob = isActiveJob,
                errorBanner = errorForThisDoc,
                onStartOrResume = { retryFailed -> onStartOrResume(document.id, retryFailed) },
                onPause = onPause,
                onClearError = onClearError
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Mode switcher: Single Page vs Full Document
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                SegmentedButton(
                    selected = !viewAllMode,
                    onClick = { viewAllMode = false },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("mode_page_button")
                ) {
                    Text(stringResource(R.string.mode_page))
                }
                SegmentedButton(
                    selected = viewAllMode,
                    onClick = { viewAllMode = true },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("mode_all_button")
                ) {
                    Text(stringResource(R.string.mode_all))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (viewAllMode) {
                FullDocumentTextView(
                    pages = pages,
                    fontFamily = editorFontFamily,
                    textSizeSp = settings.editorTextSizeSp,
                    lineHeight = editorLineHeight,
                    isRunning = isActiveJob,
                    onSavePageText = { pageNum, text -> onSavePageText(document.id, pageNum, text) },
                    onRetryPage = { pageNum -> onRetrySinglePage(document.id, pageNum) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                // Page filter chips when document has failures or multiple pages
                if (pages.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            FilterChip(
                                selected = activeFilter == PageFilter.ALL,
                                onClick = { activeFilter = PageFilter.ALL },
                                label = { Text("${stringResource(R.string.filter_all)} (${pages.size})") }
                            )
                        }
                        if (document.completedPages > 0) {
                            item {
                                FilterChip(
                                    selected = activeFilter == PageFilter.COMPLETED,
                                    onClick = { activeFilter = PageFilter.COMPLETED },
                                    label = { Text("${stringResource(R.string.filter_completed)} (${document.completedPages})") }
                                )
                            }
                        }
                        val pendingCount = pages.count {
                            it.pageStatus != PageStatus.COMPLETED && it.pageStatus != PageStatus.FAILED
                        }
                        if (pendingCount > 0) {
                            item {
                                FilterChip(
                                    selected = activeFilter == PageFilter.PENDING,
                                    onClick = { activeFilter = PageFilter.PENDING },
                                    label = { Text("${stringResource(R.string.filter_pending)} ($pendingCount)") }
                                )
                            }
                        }
                        if (document.failedPages > 0) {
                            item {
                                FilterChip(
                                    selected = activeFilter == PageFilter.FAILED,
                                    onClick = { activeFilter = PageFilter.FAILED },
                                    label = { Text("${stringResource(R.string.filter_failed)} (${document.failedPages})") }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Numbered page status selector strip (no thumbnails ever!)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(filteredPages, key = { it.pageNumber }) { p ->
                            PageNumberChip(
                                page = p,
                                selected = p.pageNumber == selectedPageNumber,
                                onClick = { selectedPageNumber = p.pageNumber }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Single page RTL editable text sheet
                if (currentPage != null) {
                    SinglePageEditorCard(
                        documentId = document.id,
                        page = currentPage,
                        totalPages = document.totalPages,
                        fontFamily = editorFontFamily,
                        textSizeSp = settings.editorTextSizeSp,
                        lineHeight = editorLineHeight,
                        isRunning = isActiveJob,
                        onPrevPage = {
                            val idx = pages.indexOfFirst { it.pageNumber == currentPage.pageNumber }
                            if (idx > 0) selectedPageNumber = pages[idx - 1].pageNumber
                        },
                        onNextPage = {
                            val idx = pages.indexOfFirst { it.pageNumber == currentPage.pageNumber }
                            if (idx in 0 until pages.lastIndex) selectedPageNumber = pages[idx + 1].pageNumber
                        },
                        onRetryPage = { onRetrySinglePage(document.id, currentPage.pageNumber) },
                        onSaveText = { newText ->
                            onSavePageText(document.id, currentPage.pageNumber, newText)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 14.dp)
                    )
                }
            }
        }
    }

    if (showExportDialog && document != null) {
        ExportDialog(
            language = settings.ocrLanguage,
            onDismiss = { showExportDialog = false },
            onSelectFormat = { format, includeMarkers ->
                showExportDialog = false
                onExport(document, format, includeMarkers)
            }
        )
    }
}

@Composable
private fun ProgressControlCard(
    document: DocumentEntity,
    processorState: ProcessorState,
    isActiveJob: Boolean,
    errorBanner: String?,
    onStartOrResume: (Boolean) -> Unit,
    onPause: () -> Unit,
    onClearError: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val progress = if (document.totalPages > 0) {
        (document.completedPages.toFloat() / document.totalPages.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val hasPending = document.completedPages + document.failedPages < document.totalPages
    val isRateLimited = isActiveJob && processorState.rateLimitSecondsRemaining > 0

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (isRateLimited) {
            if (isDark) WarningAmber.copy(alpha = 0.22f) else WarningAmberContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isRateLimited) WarningAmber.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.pages_progress_format,
                        document.completedPages,
                        document.totalPages
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                DocumentStatusBadge(
                    status = when {
                        isRateLimited -> com.example.data.local.DocumentStatus.RATE_LIMITED
                        isActiveJob -> com.example.data.local.DocumentStatus.PROCESSING
                        else -> document.documentStatus
                    },
                    failedPages = document.failedPages
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = if (isRateLimited) {
                    if (isDark) WarningAmberDark else WarningAmber
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round
            )

            AnimatedVisibility(visible = isActiveJob) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRateLimited) {
                        Icon(
                            imageVector = Icons.Outlined.HourglassTop,
                            contentDescription = null,
                            tint = if (isDark) WarningAmberDark else WarningAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                R.string.rate_limit_countdown,
                                processorState.rateLimitSecondsRemaining
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isDark) WarningAmberDark else WarningAmber
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = processorState.statusNoticeUr ?: stringResource(
                                R.string.processing_page_status,
                                processorState.currentPageNumber,
                                processorState.totalPages
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (errorBanner != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errorBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClearError) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.action_close),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (!isActiveJob && (hasPending || document.failedPages > 0)) {
                Spacer(modifier = Modifier.height(10.dp))
                if (hasPending && document.completedPages > 0) {
                    Text(
                        text = stringResource(R.string.interrupted_resume_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasPending) {
                        Button(
                            onClick = { onStartOrResume(true) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("resume_processing_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (document.completedPages == 0 && document.failedPages == 0) {
                                        R.string.action_start
                                    } else {
                                        R.string.action_resume
                                    }
                                )
                            )
                        }
                    }
                    if (document.failedPages > 0) {
                        OutlinedButton(
                            onClick = { onStartOrResume(true) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("retry_failed_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_retry_failed))
                        }
                    }
                }
            } else if (isActiveJob) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onPause,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pause_processing_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_pause))
                }
            }
        }
    }
}

@Composable
private fun PageNumberChip(
    page: PageEntity,
    selected: Boolean,
    onClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val bgColor = when {
        selected -> MaterialTheme.colorScheme.primary
        page.pageStatus == PageStatus.COMPLETED ->
            if (isDark) SuccessJade.copy(alpha = 0.25f) else SuccessJadeContainer
        page.pageStatus == PageStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        page.pageStatus == PageStatus.RATE_LIMITED ->
            if (isDark) WarningAmber.copy(alpha = 0.28f) else WarningAmberContainer
        page.pageStatus == PageStatus.PROCESSING -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fgColor = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        page.pageStatus == PageStatus.COMPLETED -> if (isDark) SuccessJadeDark else SuccessJade
        page.pageStatus == PageStatus.FAILED -> MaterialTheme.colorScheme.error
        page.pageStatus == PageStatus.RATE_LIMITED -> if (isDark) WarningAmberDark else WarningAmber
        page.pageStatus == PageStatus.PROCESSING -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("page_chip_${page.pageNumber}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = if (!selected) BorderStroke(1.dp, fgColor.copy(alpha = 0.28f)) else null
    ) {
        Text(
            text = "${page.pageNumber}",
            style = MaterialTheme.typography.labelLarge,
            color = fgColor,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun SinglePageEditorCard(
    documentId: Long,
    page: PageEntity,
    totalPages: Int,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    textSizeSp: Int,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    isRunning: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onRetryPage: () -> Unit,
    onSaveText: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draftText by remember(page.id) { mutableStateOf(page.extractedText) }
    var isSaving by remember { mutableStateOf(false) }
    val latestDraft by rememberUpdatedState(draftText)
    val latestSaved by rememberUpdatedState(page.extractedText)
    val latestOnSave by rememberUpdatedState(onSaveText)

    // Flush unsaved edits immediately when switching pages or leaving the editor
    DisposableEffect(page.id) {
        onDispose {
            if (latestDraft != latestSaved) {
                latestOnSave(latestDraft)
            }
        }
    }

    // Sync incoming OCR text if this page updated in the DB while not dirty
    LaunchedEffect(page.extractedText, page.status) {
        if (page.extractedText != draftText && !isSaving) {
            draftText = page.extractedText
        }
    }

    // Debounced auto-save when user edits extracted text
    LaunchedEffect(draftText) {
        if (draftText != page.extractedText) {
            isSaving = true
            delay(450)
            onSaveText(draftText)
            isSaving = false
        }
    }

    val wordCount = remember(draftText) { countWords(draftText) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Page navigation & status header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    enabled = page.pageNumber > 1,
                    onClick = onPrevPage,
                    modifier = Modifier.testTag("prev_page_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.prev_page)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.page_of_total_format, page.pageNumber, totalPages),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PageStatusBadge(status = page.pageStatus)
                        if (wordCount > 0) {
                            Text(
                                text = stringResource(R.string.word_count_format, wordCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                IconButton(
                    enabled = !isRunning,
                    onClick = onRetryPage,
                    modifier = Modifier.testTag("re_ocr_page_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.re_ocr_page),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    enabled = page.pageNumber < totalPages,
                    onClick = onNextPage,
                    modifier = Modifier.testTag("next_page_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.next_page)
                    )
                }
            }

            // Explicit error card for failed pages (never silently skipped!)
            if (page.pageStatus == PageStatus.FAILED && !page.errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.page_error_prefix, page.errorMessage),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRetryPage,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.testTag("retry_single_page_button")
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            } else if (page.pageStatus == PageStatus.COMPLETED && OcrConstants.isLowTextExtraction(draftText)) {
                LowTextWarningCard(
                    isRunning = isRunning,
                    onRetryPage = onRetryPage,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }

            // Pure editable RTL text area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    if (draftText.isEmpty()) {
                        Text(
                            text = stringResource(R.string.text_editor_placeholder),
                            style = TextStyle(
                                fontFamily = fontFamily,
                                fontSize = textSizeSp.sp,
                                lineHeight = lineHeight,
                                textAlign = TextAlign.Right,
                                textDirection = TextDirection.Rtl,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    BasicTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        textStyle = TextStyle(
                            fontFamily = fontFamily,
                            fontSize = textSizeSp.sp,
                            lineHeight = lineHeight,
                            textAlign = TextAlign.Right,
                            textDirection = TextDirection.Rtl,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp)
                            .testTag("page_text_editor")
                    )
                }
            }

            // Subtle auto-save footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isSaving) {
                        stringResource(R.string.unsaved_changes_hint)
                    } else {
                        stringResource(R.string.auto_saved_hint)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "RTL",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun LowTextWarningCard(
    isRunning: Boolean,
    onRetryPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val container = if (isDark) WarningAmber.copy(alpha = 0.22f) else WarningAmberContainer
    val accent = if (isDark) WarningAmberDark else WarningAmber

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("low_text_warning_card"),
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.low_text_warning_msg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                enabled = !isRunning,
                onClick = onRetryPage,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier.testTag("retry_low_text_button")
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}

@Composable
private fun FullDocumentTextView(
    pages: List<PageEntity>,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    textSizeSp: Int,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    isRunning: Boolean,
    onSavePageText: (Int, String) -> Unit,
    onRetryPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasAnyContent = pages.any { it.extractedText.isNotBlank() || it.pageStatus == PageStatus.FAILED }
    if (!hasAnyContent) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.all_text_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(pages, key = { it.id }) { page ->
            EditableDocumentPageBlock(
                page = page,
                fontFamily = fontFamily,
                textSizeSp = textSizeSp,
                lineHeight = lineHeight,
                isRunning = isRunning,
                onSaveText = { newText -> onSavePageText(page.pageNumber, newText) },
                onRetryPage = { onRetryPage(page.pageNumber) }
            )
        }
    }
}

@Composable
private fun EditableDocumentPageBlock(
    page: PageEntity,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    textSizeSp: Int,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    isRunning: Boolean,
    onSaveText: (String) -> Unit,
    onRetryPage: () -> Unit
) {
    var text by remember(page.id) { mutableStateOf(page.extractedText) }
    val latestText by rememberUpdatedState(text)
    val latestSaved by rememberUpdatedState(page.extractedText)
    val latestOnSave by rememberUpdatedState(onSaveText)

    DisposableEffect(page.id) {
        onDispose {
            if (latestText != latestSaved) {
                latestOnSave(latestText)
            }
        }
    }

    LaunchedEffect(page.extractedText) {
        if (page.extractedText != text) text = page.extractedText
    }
    LaunchedEffect(text) {
        if (text != page.extractedText) {
            delay(500)
            onSaveText(text)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.page_label_format, page.pageNumber),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PageStatusBadge(status = page.pageStatus)
                    if (page.pageStatus == PageStatus.FAILED) {
                        TextButton(onClick = onRetryPage) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (page.pageStatus == PageStatus.FAILED && !page.errorMessage.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.page_error_prefix, page.errorMessage),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            } else if (page.pageStatus == PageStatus.COMPLETED && OcrConstants.isLowTextExtraction(text)) {
                LowTextWarningCard(
                    isRunning = isRunning,
                    onRetryPage = onRetryPage,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                if (text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.text_editor_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(
                        fontFamily = fontFamily,
                        fontSize = textSizeSp.sp,
                        lineHeight = lineHeight,
                        textAlign = TextAlign.Right,
                        textDirection = TextDirection.Rtl,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
