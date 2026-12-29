package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentStatus
import com.example.data.local.ExportFormat
import com.example.data.local.OcrLanguage
import com.example.data.local.SettingsState
import com.example.domain.ProcessorState
import com.example.ui.theme.NotoNastaliqUrdu
import com.example.ui.theme.SuccessJade
import com.example.ui.theme.SuccessJadeContainer
import com.example.ui.theme.SuccessJadeDark
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import com.example.ui.theme.WarningAmberDark

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    documents: List<DocumentEntity>,
    settings: SettingsState,
    processorState: ProcessorState,
    isImporting: Boolean,
    isExporting: Boolean = false,
    onPickPdf: () -> Unit,
    onSelectLanguage: (OcrLanguage) -> Unit = {},
    onToggleDiacritics: (Boolean) -> Unit = {},
    onToggleLayout: (Boolean) -> Unit = {},
    onOpenDocument: (Long) -> Unit,
    onResumeDocument: (Long) -> Unit,
    onPauseProcessing: () -> Unit,
    onExportDocument: (DocumentEntity, ExportFormat, Boolean) -> Unit = { _, _, _ -> },
    onDeleteDocument: (DocumentEntity) -> Unit,
    onOpenSettings: () -> Unit
) {
    var pendingDeleteDoc by remember { mutableStateOf<DocumentEntity?>(null) }
    var pendingExportDoc by remember { mutableStateOf<DocumentEntity?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            fontFamily = NotoNastaliqUrdu,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.nav_settings),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (documents.isNotEmpty() && !isImporting) {
                ExtendedFloatingActionButton(
                    onClick = onPickPdf,
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = null
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.action_new_pdf),
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("pick_pdf_fab")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 100.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "subtitle") {
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                item(key = "api_banner") {
                    AnimatedVisibility(
                        visible = !settings.isReadyForOcr,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        ApiKeyMissingBanner(onOpenSettings = onOpenSettings)
                    }
                }

                item(key = "extraction_options") {
                    ExtractionOptionsCard(
                        settings = settings,
                        onSelectLanguage = onSelectLanguage,
                        onToggleDiacritics = onToggleDiacritics,
                        onToggleLayout = onToggleLayout,
                        onOpenSettings = onOpenSettings
                    )
                }

                if (isImporting) {
                    item(key = "importing_card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = stringResource(R.string.importing_pdf),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                if (documents.isEmpty() && !isImporting) {
                    item(key = "empty_state") {
                        EmptyLibraryState(onPickPdf = onPickPdf)
                    }
                } else {
                    items(documents, key = { it.id }) { doc ->
                        val isActiveJob = processorState.isRunning && processorState.activeDocumentId == doc.id
                        val liveStatus = when {
                            isActiveJob && processorState.rateLimitSecondsRemaining > 0 -> DocumentStatus.RATE_LIMITED
                            isActiveJob -> DocumentStatus.PROCESSING
                            else -> doc.documentStatus
                        }
                        DocumentCard(
                            document = doc,
                            displayStatus = liveStatus,
                            isActiveJob = isActiveJob,
                            isExporting = isExporting,
                            rateLimitRemaining = if (isActiveJob) processorState.rateLimitSecondsRemaining else 0,
                            onOpen = { onOpenDocument(doc.id) },
                            onResume = { onResumeDocument(doc.id) },
                            onPause = onPauseProcessing,
                            onExport = { pendingExportDoc = doc },
                            onDelete = { pendingDeleteDoc = doc }
                        )
                    }
                }
            }
        }
    }

    pendingDeleteDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDoc = null },
            title = { Text(stringResource(R.string.delete_doc_title)) },
            text = { Text(stringResource(R.string.delete_doc_message, target.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDocument(target)
                        pendingDeleteDoc = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteDoc = null },
                    modifier = Modifier.testTag("cancel_delete_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    pendingExportDoc?.let { target ->
        ExportDialog(
            language = settings.ocrLanguage,
            onDismiss = { pendingExportDoc = null },
            onSelectFormat = { format, includeMarkers ->
                pendingExportDoc = null
                onExportDocument(target, format, includeMarkers)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtractionOptionsCard(
    settings: SettingsState,
    onSelectLanguage: (OcrLanguage) -> Unit,
    onToggleDiacritics: (Boolean) -> Unit,
    onToggleLayout: (Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val engineContainer = if (settings.isReadyForOcr) {
        if (isDark) SuccessJade.copy(alpha = 0.25f) else SuccessJadeContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val engineContent = if (settings.isReadyForOcr) {
        if (isDark) SuccessJadeDark else SuccessJade
    } else {
        MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("extraction_options_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.extraction_options_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("engine_status_pill")
                        .clickable(onClick = onOpenSettings),
                    shape = RoundedCornerShape(50),
                    color = engineContainer,
                    contentColor = engineContent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (settings.useCustomApiKey) Icons.Outlined.Key
                            else Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                when {
                                    !settings.useCustomApiKey -> R.string.firebase_ai_ready_pill
                                    settings.hasApiKey -> R.string.api_key_ready_pill
                                    else -> R.string.api_key_missing_pill
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.extraction_lang_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OcrLanguage.entries.forEach { lang ->
                    val selected = settings.ocrLanguage == lang
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectLanguage(lang) },
                        label = {
                            Text(
                                text = ocrLanguageLabel(lang),
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("lang_chip_${lang.code}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleDiacritics(!settings.preserveDiacritics) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.option_preserve_diacritics),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.option_preserve_diacritics_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.preserveDiacritics,
                    onCheckedChange = onToggleDiacritics,
                    modifier = Modifier.testTag("toggle_preserve_diacritics")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleLayout(!settings.preserveLayout) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.option_preserve_layout),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.option_preserve_layout_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.preserveLayout,
                    onCheckedChange = onToggleLayout,
                    modifier = Modifier.testTag("toggle_preserve_layout")
                )
            }
        }
    }
}

@Composable
private fun ApiKeyMissingBanner(onOpenSettings: () -> Unit) {
    val isDark = isSystemInDarkTheme()
    val container = if (isDark) WarningAmber.copy(alpha = 0.2f) else WarningAmberContainer
    val accent = if (isDark) WarningAmberDark else WarningAmber

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("api_key_missing_banner"),
        shape = RoundedCornerShape(18.dp),
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.api_key_missing_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = accent
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.api_key_missing_banner_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(
                onClick = onOpenSettings,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier.testTag("banner_open_settings_button")
            ) {
                Text(
                    text = stringResource(R.string.action_go_settings),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(onPickPdf: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 1.dp
        ) {
            Image(
                painter = painterResource(R.drawable.empty_manuscript_art_1798448340958),
                contentDescription = stringResource(R.string.empty_library_title),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .height(210.dp)
                    .clip(RoundedCornerShape(26.dp))
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.empty_library_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.empty_library_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(26.dp))
        Button(
            onClick = onPickPdf,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            modifier = Modifier.testTag("empty_pick_pdf_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.action_pick_pdf),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun DocumentCard(
    document: DocumentEntity,
    displayStatus: DocumentStatus,
    isActiveJob: Boolean,
    isExporting: Boolean,
    rateLimitRemaining: Int,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val progress = if (document.totalPages > 0) {
        (document.completedPages.toFloat() / document.totalPages.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val hasRemaining = document.completedPages < document.totalPages || document.failedPages > 0

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("document_card_${document.id}")
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActiveJob) 1.5.dp else 1.dp,
            color = if (isActiveJob) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DocumentStatusBadge(
                            status = displayStatus,
                            failedPages = document.failedPages
                        )
                        if (document.failedPages > 0) {
                            StatusBadge(
                                label = stringResource(R.string.failed_pages_badge, document.failedPages),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_doc_${document.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = when {
                    displayStatus == DocumentStatus.RATE_LIMITED -> WarningAmber
                    document.completedPages == document.totalPages && document.failedPages == 0 ->
                        MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.pages_progress_format,
                            document.completedPages,
                            document.totalPages
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isActiveJob && rateLimitRemaining > 0) {
                        Text(
                            text = stringResource(R.string.rate_limit_countdown, rateLimitRemaining),
                            style = MaterialTheme.typography.bodySmall,
                            color = WarningAmber
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (document.completedPages > 0) {
                        TextButton(
                            enabled = !isExporting,
                            onClick = onExport,
                            modifier = Modifier.testTag("quick_export_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_export))
                        }
                    }

                    if (isActiveJob) {
                        TextButton(
                            onClick = onPause,
                            modifier = Modifier.testTag("pause_doc_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_pause))
                        }
                    } else if (hasRemaining) {
                        TextButton(
                            onClick = onResume,
                            modifier = Modifier.testTag("resume_doc_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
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
                }
            }
        }
    }
}
