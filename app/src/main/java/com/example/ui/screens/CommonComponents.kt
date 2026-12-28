package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentStatus
import com.example.data.local.ExportFormat
import com.example.data.local.OcrLanguage
import com.example.data.local.PageStatus
import com.example.ui.theme.SuccessJade
import com.example.ui.theme.SuccessJadeContainer
import com.example.ui.theme.SuccessJadeDark
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import com.example.ui.theme.WarningAmberDark

@Composable
fun StatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun DocumentStatusBadge(status: DocumentStatus, failedPages: Int, modifier: Modifier = Modifier) {
    val isDark = isSystemInDarkTheme()
    val (labelRes, bg, fg) = when (status) {
        DocumentStatus.COMPLETED -> Triple(
            R.string.status_completed,
            if (isDark) SuccessJade.copy(alpha = 0.28f) else SuccessJadeContainer,
            if (isDark) SuccessJadeDark else SuccessJade
        )
        DocumentStatus.PROCESSING -> Triple(
            R.string.status_processing,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        DocumentStatus.RATE_LIMITED -> Triple(
            R.string.status_rate_limited,
            if (isDark) WarningAmber.copy(alpha = 0.30f) else WarningAmberContainer,
            if (isDark) WarningAmberDark else WarningAmber
        )
        DocumentStatus.COMPLETED_WITH_ERRORS -> Triple(
            R.string.status_has_errors,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error
        )
        DocumentStatus.PAUSED -> {
            if (failedPages > 0) {
                Triple(
                    R.string.status_has_errors,
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.error
                )
            } else {
                Triple(
                    R.string.status_paused,
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        DocumentStatus.PENDING -> Triple(
            R.string.status_pending,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    StatusBadge(
        label = stringResource(labelRes),
        containerColor = bg,
        contentColor = fg,
        modifier = modifier
    )
}

@Composable
fun PageStatusBadge(status: PageStatus, modifier: Modifier = Modifier) {
    val isDark = isSystemInDarkTheme()
    val (labelRes, bg, fg) = when (status) {
        PageStatus.COMPLETED -> Triple(
            R.string.status_completed,
            if (isDark) SuccessJade.copy(alpha = 0.28f) else SuccessJadeContainer,
            if (isDark) SuccessJadeDark else SuccessJade
        )
        PageStatus.PROCESSING -> Triple(
            R.string.status_processing,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        PageStatus.RATE_LIMITED -> Triple(
            R.string.status_rate_limited,
            if (isDark) WarningAmber.copy(alpha = 0.30f) else WarningAmberContainer,
            if (isDark) WarningAmberDark else WarningAmber
        )
        PageStatus.FAILED -> Triple(
            R.string.status_failed,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error
        )
        PageStatus.PENDING -> Triple(
            R.string.status_pending,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    StatusBadge(
        label = stringResource(labelRes),
        containerColor = bg,
        contentColor = fg,
        modifier = modifier
    )
}

fun countWords(text: String): Int {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return 0
    return trimmed.split(Regex("""\s+""")).count { it.isNotBlank() }
}

@Composable
fun ocrLanguageLabel(language: OcrLanguage): String = when (language) {
    OcrLanguage.AUTO -> stringResource(R.string.lang_auto)
    OcrLanguage.URDU -> stringResource(R.string.lang_urdu)
    OcrLanguage.ARABIC -> stringResource(R.string.lang_arabic)
    OcrLanguage.PERSIAN -> stringResource(R.string.lang_persian)
}

@Composable
fun ExportDialog(
    language: OcrLanguage = OcrLanguage.AUTO,
    onDismiss: () -> Unit,
    onSelectFormat: (ExportFormat, Boolean) -> Unit
) {
    var includePageMarkers by remember { mutableStateOf(true) }
    val langLabel = ocrLanguageLabel(language)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.export_dialog_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.export_language_hint, langLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                ExportOptionCard(
                    icon = Icons.Outlined.TextSnippet,
                    title = stringResource(R.string.export_format_txt),
                    description = stringResource(R.string.export_format_txt_desc),
                    testTag = "export_txt_option",
                    onClick = { onSelectFormat(ExportFormat.TXT, includePageMarkers) }
                )
                ExportOptionCard(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.export_format_docx),
                    description = stringResource(R.string.export_format_docx_desc),
                    testTag = "export_docx_option",
                    onClick = { onSelectFormat(ExportFormat.DOCX, includePageMarkers) }
                )
                ExportOptionCard(
                    icon = Icons.Outlined.MenuBook,
                    title = stringResource(R.string.export_format_epub),
                    description = stringResource(R.string.export_format_epub_desc),
                    testTag = "export_epub_option",
                    onClick = { onSelectFormat(ExportFormat.EPUB, includePageMarkers) }
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { includePageMarkers = !includePageMarkers }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = includePageMarkers,
                        onCheckedChange = { includePageMarkers = it },
                        modifier = Modifier.testTag("export_page_markers_checkbox")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.export_include_markers),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ExportOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
