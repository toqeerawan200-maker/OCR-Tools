package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores non-sensitive app preferences locally.
 * No API key is ever requested or stored; Gemini runs via Firebase AI Logic and App Check.
 */
class SecureSettingsStore(context: Context) {
    private val appPrefs = context.applicationContext.getSharedPreferences(
        APP_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsState> = _settings.asStateFlow()

    private fun loadSettings(): SettingsState {
        val rawModel = appPrefs.getString(KEY_MODEL, OcrConstants.FIREBASE_DEFAULT_MODEL)
            ?.takeIf { it.isNotBlank() } ?: OcrConstants.FIREBASE_DEFAULT_MODEL
        val model = if (rawModel in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS) {
            rawModel
        } else {
            appPrefs.edit().putString(KEY_MODEL, OcrConstants.FIREBASE_DEFAULT_MODEL).apply()
            OcrConstants.FIREBASE_DEFAULT_MODEL
        }
        val delay = appPrefs.getInt(KEY_DELAY_SEC, 2).coerceIn(0, 30)
        val retries = appPrefs.getInt(KEY_MAX_RETRIES, 3).coerceIn(1, 8)
        val font = runCatching {
            EditorFont.valueOf(appPrefs.getString(KEY_FONT, EditorFont.NASKH.name) ?: EditorFont.NASKH.name)
        }.getOrDefault(EditorFont.NASKH)
        val textSize = appPrefs.getInt(KEY_TEXT_SIZE, 18).coerceIn(14, 28)
        val ocrLanguage = runCatching {
            OcrLanguage.valueOf(
                appPrefs.getString(KEY_OCR_LANGUAGE, OcrLanguage.AUTO.name) ?: OcrLanguage.AUTO.name
            )
        }.getOrDefault(OcrLanguage.AUTO)
        val preserveDiacritics = appPrefs.getBoolean(KEY_PRESERVE_DIACRITICS, false)
        val preserveLayout = appPrefs.getBoolean(KEY_PRESERVE_LAYOUT, true)
        return SettingsState(
            selectedModel = model,
            delayBetweenPagesSec = delay,
            maxRetriesPerPage = retries,
            editorFont = font,
            editorTextSizeSp = textSize,
            ocrLanguage = ocrLanguage,
            preserveDiacritics = preserveDiacritics,
            preserveLayout = preserveLayout
        )
    }

    fun setSelectedModel(modelId: String) {
        val clean = modelId.trim().removePrefix("models/")
        if (clean !in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS) return
        appPrefs.edit().putString(KEY_MODEL, clean).apply()
        _settings.value = _settings.value.copy(selectedModel = clean)
    }

    fun setDelayBetweenPagesSec(seconds: Int) {
        val clamped = seconds.coerceIn(0, 30)
        appPrefs.edit().putInt(KEY_DELAY_SEC, clamped).apply()
        _settings.value = _settings.value.copy(delayBetweenPagesSec = clamped)
    }

    fun setMaxRetriesPerPage(retries: Int) {
        val clamped = retries.coerceIn(1, 8)
        appPrefs.edit().putInt(KEY_MAX_RETRIES, clamped).apply()
        _settings.value = _settings.value.copy(maxRetriesPerPage = clamped)
    }

    fun setEditorFont(font: EditorFont) {
        appPrefs.edit().putString(KEY_FONT, font.name).apply()
        _settings.value = _settings.value.copy(editorFont = font)
    }

    fun setEditorTextSizeSp(size: Int) {
        val clamped = size.coerceIn(14, 28)
        appPrefs.edit().putInt(KEY_TEXT_SIZE, clamped).apply()
        _settings.value = _settings.value.copy(editorTextSizeSp = clamped)
    }

    fun setOcrLanguage(language: OcrLanguage) {
        appPrefs.edit().putString(KEY_OCR_LANGUAGE, language.name).apply()
        _settings.value = _settings.value.copy(ocrLanguage = language)
    }

    fun setPreserveDiacritics(enabled: Boolean) {
        appPrefs.edit().putBoolean(KEY_PRESERVE_DIACRITICS, enabled).apply()
        _settings.value = _settings.value.copy(preserveDiacritics = enabled)
    }

    fun setPreserveLayout(enabled: Boolean) {
        appPrefs.edit().putBoolean(KEY_PRESERVE_LAYOUT, enabled).apply()
        _settings.value = _settings.value.copy(preserveLayout = enabled)
    }

    companion object {
        private const val APP_PREFS_NAME = "matn_nigar_settings"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_DELAY_SEC = "delay_between_pages_sec"
        private const val KEY_MAX_RETRIES = "max_retries_per_page"
        private const val KEY_FONT = "editor_font"
        private const val KEY_TEXT_SIZE = "editor_text_size_sp"
        private const val KEY_OCR_LANGUAGE = "ocr_language"
        private const val KEY_PRESERVE_DIACRITICS = "preserve_diacritics"
        private const val KEY_PRESERVE_LAYOUT = "preserve_layout"
    }
}
