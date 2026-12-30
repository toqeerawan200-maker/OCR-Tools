package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.EditorFont
import com.example.data.local.OcrConstants
import com.example.data.local.SettingsState
import com.example.ui.ConnectionTestState
import com.example.ui.theme.NotoNaskhArabic
import com.example.ui.theme.NotoNastaliqUrdu
import com.example.ui.theme.SuccessJade
import com.example.ui.theme.SuccessJadeContainer
import com.example.ui.theme.SuccessJadeDark
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: SettingsState,
    maskedKeyPreview: String,
    connectionTestState: ConnectionTestState,
    crashLogText: String = "",
    onBack: () -> Unit,
    onToggleCustomApiKey: (Boolean) -> Unit = {},
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: (String?) -> Unit,
    onSelectModel: (String) -> Unit,
    onSetDelay: (Int) -> Unit,
    onSetMaxRetries: (Int) -> Unit,
    onSetFont: (EditorFont) -> Unit,
    onSetTextSize: (Int) -> Unit,
    onRefreshCrashLog: () -> Unit = {},
    onClearCrashLog: () -> Unit = {},
    onNotify: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    var apiKeyInput by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var customModelInput by remember { mutableStateOf("") }
    val isDark = isSystemInDarkTheme()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val crashLogCopiedMsg = stringResource(R.string.crash_log_copied)

    LaunchedEffect(Unit) {
        onRefreshCrashLog()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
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
                    bottom = 36.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. OCR Engine: Firebase AI Logic (default) or Custom Gemini API Key (OkHttp)
                item(key = "api_key_section") {
                    SettingsCard(
                        icon = if (settings.useCustomApiKey) Icons.Outlined.Key else Icons.Outlined.AutoAwesome,
                        title = stringResource(R.string.settings_api_section),
                        description = stringResource(
                            if (settings.useCustomApiKey) R.string.settings_api_desc
                            else R.string.settings_firebase_desc
                        )
                    ) {
                        StatusBadge(
                            label = when {
                                !settings.useCustomApiKey ->
                                    stringResource(R.string.settings_firebase_active_badge)
                                settings.hasApiKey ->
                                    stringResource(R.string.settings_api_status_saved) +
                                        if (maskedKeyPreview.isNotBlank()) " ($maskedKeyPreview)" else ""
                                else ->
                                    stringResource(R.string.settings_api_status_missing)
                            },
                            containerColor = if (settings.isReadyForOcr) {
                                if (isDark) SuccessJade.copy(alpha = 0.28f) else SuccessJadeContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            contentColor = if (settings.isReadyForOcr) {
                                if (isDark) SuccessJadeDark else SuccessJade
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleCustomApiKey(!settings.useCustomApiKey) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_use_custom_key_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.settings_use_custom_key_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.useCustomApiKey,
                                onCheckedChange = onToggleCustomApiKey,
                                modifier = Modifier.testTag("toggle_custom_api_key")
                            )
                        }

                        if (settings.useCustomApiKey) {
                            Spacer(modifier = Modifier.height(8.dp))
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = {
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                            Text(stringResource(R.string.settings_api_label))
                                        }
                                    },
                                    placeholder = { Text(stringResource(R.string.settings_api_placeholder)) },
                                    singleLine = true,
                                    visualTransformation = if (showApiKey) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { showApiKey = !showApiKey },
                                            modifier = Modifier.testTag("toggle_api_key_visibility")
                                        ) {
                                            Icon(
                                                imageVector = if (showApiKey) Icons.Outlined.VisibilityOff
                                                else Icons.Outlined.Visibility,
                                                contentDescription = stringResource(
                                                    if (showApiKey) R.string.settings_api_hide
                                                    else R.string.settings_api_show
                                                )
                                            )
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("api_key_input")
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onSaveApiKey(apiKeyInput)
                                        if (apiKeyInput.isNotBlank()) apiKeyInput = ""
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("save_api_key_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Save,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_save))
                                }

                                if (settings.hasApiKey) {
                                    OutlinedButton(
                                        onClick = {
                                            apiKeyInput = ""
                                            onClearApiKey()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                        ),
                                        modifier = Modifier.testTag("clear_api_key_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = stringResource(R.string.settings_api_clear),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.settings_api_clear))
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        val canTest = !connectionTestState.isTesting &&
                            (!settings.useCustomApiKey || settings.hasApiKey || apiKeyInput.isNotBlank())
                        OutlinedButton(
                            enabled = canTest,
                            onClick = {
                                onTestConnection(
                                    if (settings.useCustomApiKey) apiKeyInput.takeIf { it.isNotBlank() } else null
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_connection_button")
                        ) {
                            if (connectionTestState.isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_test_connection))
                        }

                        connectionTestState.successMessage?.let { msg ->
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = if (isDark) SuccessJadeDark else SuccessJade,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDark) SuccessJadeDark else SuccessJade
                                )
                            }
                        }
                        connectionTestState.errorMessage?.let { err ->
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.settings_test_failed, err),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // 2. Gemini Model Selection Section
                item(key = "model_section") {
                    SettingsCard(
                        icon = Icons.Outlined.AutoAwesome,
                        title = stringResource(R.string.settings_model_section),
                        description = stringResource(R.string.settings_model_desc)
                    ) {
                        val availablePresets = if (settings.useCustomApiKey) {
                            OcrConstants.REST_API_MODELS
                        } else {
                            OcrConstants.FIREBASE_SUPPORTED_MODELS
                        }
                        availablePresets.forEach { option ->
                            val isSelected = settings.selectedModel == option.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .testTag("model_option_${option.id}")
                                    .clickable { onSelectModel(option.id) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { onSelectModel(option.id) }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.labelUr,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = option.id,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                textDirection = TextDirection.Ltr
                                            ),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (option.descUr.isNotBlank()) {
                                            Text(
                                                text = option.descUr,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (settings.useCustomApiKey) {
                            if (settings.fetchedModels.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "API سے دستیاب ماڈلز:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    settings.fetchedModels.take(12).forEach { modelId ->
                                        FilterChip(
                                            selected = settings.selectedModel == modelId,
                                            onClick = { onSelectModel(modelId) },
                                            label = {
                                                Text(
                                                    text = modelId,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        textDirection = TextDirection.Ltr
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    OutlinedTextField(
                                        value = customModelInput,
                                        onValueChange = { customModelInput = it },
                                        label = {
                                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                                Text(stringResource(R.string.settings_custom_model_label))
                                            }
                                        },
                                        placeholder = { Text(OcrConstants.REST_DEFAULT_MODEL) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("custom_model_input")
                                    )
                                }
                                Button(
                                    enabled = customModelInput.isNotBlank(),
                                    onClick = {
                                        onSelectModel(customModelInput)
                                        customModelInput = ""
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("apply_custom_model_button")
                                ) {
                                    Text(stringResource(R.string.settings_custom_model_apply))
                                }
                            }
                        }
                    }
                }

                // 3. Processing & Rate Limit Pacing Section
                item(key = "processing_section") {
                    SettingsCard(
                        icon = Icons.Outlined.Tune,
                        title = stringResource(R.string.settings_processing_section),
                        description = stringResource(R.string.settings_delay_desc)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_delay_label, settings.delayBetweenPagesSec),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Slider(
                            value = settings.delayBetweenPagesSec.toFloat(),
                            onValueChange = { onSetDelay(it.roundToInt()) },
                            valueRange = 0f..15f,
                            steps = 14,
                            modifier = Modifier.testTag("delay_slider")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.settings_retries_label, settings.maxRetriesPerPage),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Slider(
                            value = settings.maxRetriesPerPage.toFloat(),
                            onValueChange = { onSetMaxRetries(it.roundToInt()) },
                            valueRange = 1f..6f,
                            steps = 4,
                            modifier = Modifier.testTag("retries_slider")
                        )
                    }
                }

                // 4. Typography Section
                item(key = "font_section") {
                    SettingsCard(
                        icon = Icons.Outlined.TextFields,
                        title = stringResource(R.string.settings_font_section),
                        description = ""
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = settings.editorFont == EditorFont.NASKH,
                                onClick = { onSetFont(EditorFont.NASKH) },
                                label = { Text(stringResource(R.string.settings_font_naskh)) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("font_naskh_chip")
                            )
                            FilterChip(
                                selected = settings.editorFont == EditorFont.NASTALIQ,
                                onClick = { onSetFont(EditorFont.NASTALIQ) },
                                label = { Text(stringResource(R.string.settings_font_nastaliq)) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("font_nastaliq_chip")
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.settings_text_size_label, settings.editorTextSizeSp),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Slider(
                            value = settings.editorTextSizeSp.toFloat(),
                            onValueChange = { onSetTextSize(it.roundToInt()) },
                            valueRange = 14f..26f,
                            steps = 11
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = "یہ نمونہ اردو متن ہے — الحمد للہ، فارسی و عربی حروفِ تہجی۔",
                                fontFamily = if (settings.editorFont == EditorFont.NASTALIQ) {
                                    NotoNastaliqUrdu
                                } else {
                                    NotoNaskhArabic
                                },
                                fontSize = settings.editorTextSizeSp.sp,
                                lineHeight = (settings.editorTextSizeSp *
                                    if (settings.editorFont == EditorFont.NASTALIQ) 2.2f else 1.8f).sp,
                                textAlign = TextAlign.Right,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            )
                        }
                    }
                }

                // 5. OCR Prompt & Privacy Section
                item(key = "prompt_section") {
                    SettingsCard(
                        icon = Icons.Outlined.Security,
                        title = stringResource(R.string.settings_ocr_prompt_section),
                        description = stringResource(R.string.settings_ocr_prompt_desc)
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = settings.effectiveOcrPrompt,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        textDirection = TextDirection.Ltr
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.settings_privacy_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 6. Crash Log Viewer (Saved Stack Traces)
                item(key = "crash_log_section") {
                    SettingsCard(
                        icon = Icons.Outlined.BugReport,
                        title = stringResource(R.string.settings_crash_log_section),
                        description = stringResource(R.string.settings_crash_log_desc)
                    ) {
                        val hasLog = crashLogText.isNotBlank()
                        StatusBadge(
                            label = stringResource(
                                if (hasLog) R.string.crash_log_status_present
                                else R.string.crash_log_status_empty
                            ),
                            containerColor = if (hasLog) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                if (isDark) SuccessJade.copy(alpha = 0.25f) else SuccessJadeContainer
                            },
                            contentColor = if (hasLog) {
                                MaterialTheme.colorScheme.error
                            } else {
                                if (isDark) SuccessJadeDark else SuccessJade
                            }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        if (hasLog) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 260.dp)
                                    .testTag("crash_log_viewer"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = crashLogText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            textDirection = TextDirection.Ltr
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .verticalScroll(rememberScrollState())
                                            .horizontalScroll(rememberScrollState())
                                            .padding(12.dp)
                                    )
                                }
                            }
                        } else {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = stringResource(R.string.crash_log_empty_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = hasLog,
                                onClick = {
                                    clipboard.setText(AnnotatedString(crashLogText))
                                    onNotify(crashLogCopiedMsg)
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("copy_crash_log_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.crash_log_copy))
                            }

                            OutlinedButton(
                                enabled = hasLog,
                                onClick = onClearCrashLog,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (hasLog) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("clear_crash_log_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.crash_log_clear))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    icon: ImageVector,
    title: String,
    description: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                            .size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (description.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}
