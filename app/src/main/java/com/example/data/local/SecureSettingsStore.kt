package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores app settings and encrypts the user's Gemini API key at rest
 * using Android Keystore (AES-256-GCM).
 */
class SecureSettingsStore(context: Context) {
    private val securePrefs = context.applicationContext.getSharedPreferences(
        SECURE_PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val appPrefs = context.applicationContext.getSharedPreferences(
        APP_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsState> = _settings.asStateFlow()

    private fun loadSettings(): SettingsState {
        val useCustomApiKey = appPrefs.getBoolean(KEY_USE_CUSTOM_API_KEY, false)
        val defaultForMode = if (useCustomApiKey) {
            OcrConstants.REST_DEFAULT_MODEL
        } else {
            OcrConstants.FIREBASE_DEFAULT_MODEL
        }
        val rawModel = appPrefs.getString(KEY_MODEL, defaultForMode)
            ?.takeIf { it.isNotBlank() } ?: defaultForMode
        val model = when {
            !useCustomApiKey && rawModel !in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS -> {
                appPrefs.edit().putString(KEY_MODEL, OcrConstants.FIREBASE_DEFAULT_MODEL).apply()
                OcrConstants.FIREBASE_DEFAULT_MODEL
            }
            useCustomApiKey && rawModel in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS -> {
                appPrefs.edit().putString(KEY_MODEL, OcrConstants.REST_DEFAULT_MODEL).apply()
                OcrConstants.REST_DEFAULT_MODEL
            }
            else -> rawModel
        }
        val fetched = appPrefs.getString(KEY_FETCHED_MODELS, "")
            .orEmpty()
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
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
            useCustomApiKey = useCustomApiKey,
            hasApiKey = getApiKey().isNotBlank(),
            selectedModel = model,
            fetchedModels = fetched,
            delayBetweenPagesSec = delay,
            maxRetriesPerPage = retries,
            editorFont = font,
            editorTextSizeSp = textSize,
            ocrLanguage = ocrLanguage,
            preserveDiacritics = preserveDiacritics,
            preserveLayout = preserveLayout
        )
    }

    fun getApiKey(): String {
        val cipherB64 = securePrefs.getString(KEY_API_CIPHER, null) ?: return ""
        val ivB64 = securePrefs.getString(KEY_API_IV, null) ?: return ""
        return try {
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    fun saveApiKey(rawKey: String): Result<Unit> {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return Result.success(Unit)
        }
        return try {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            securePrefs.edit()
                .putString(KEY_API_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_API_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            _settings.value = _settings.value.copy(hasApiKey = true)
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun clearApiKey() {
        runCatching {
            securePrefs.edit()
                .remove(KEY_API_CIPHER)
                .remove(KEY_API_IV)
                .apply()
        }
        _settings.value = _settings.value.copy(hasApiKey = false)
    }

    fun setUseCustomApiKey(enabled: Boolean) {
        val currentModel = _settings.value.selectedModel
        val nextModel = when {
            enabled && currentModel in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS ->
                OcrConstants.REST_DEFAULT_MODEL
            !enabled && currentModel !in OcrConstants.FIREBASE_SUPPORTED_MODEL_IDS ->
                OcrConstants.FIREBASE_DEFAULT_MODEL
            else -> currentModel
        }
        appPrefs.edit()
            .putBoolean(KEY_USE_CUSTOM_API_KEY, enabled)
            .putString(KEY_MODEL, nextModel)
            .apply()
        _settings.value = _settings.value.copy(
            useCustomApiKey = enabled,
            selectedModel = nextModel
        )
    }

    fun setSelectedModel(modelId: String) {
        val clean = modelId.trim().removePrefix("models/")
        if (clean.isEmpty()) return
        appPrefs.edit().putString(KEY_MODEL, clean).apply()
        _settings.value = _settings.value.copy(selectedModel = clean)
    }

    fun saveFetchedModels(models: List<String>) {
        val distinct = models.map { it.trim().removePrefix("models/") }
            .filter { it.isNotBlank() }
            .distinct()
        appPrefs.edit().putString(KEY_FETCHED_MODELS, distinct.joinToString("\n")).apply()
        _settings.value = _settings.value.copy(fetchedModels = distinct)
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

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "matn_nigar_gemini_api_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128

        private const val SECURE_PREFS_NAME = "secure_gemini_prefs"
        private const val APP_PREFS_NAME = "matn_nigar_settings"

        private const val KEY_API_CIPHER = "api_key_cipher"
        private const val KEY_API_IV = "api_key_iv"
        private const val KEY_USE_CUSTOM_API_KEY = "use_custom_api_key"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_FETCHED_MODELS = "fetched_models"
        private const val KEY_DELAY_SEC = "delay_between_pages_sec"
        private const val KEY_MAX_RETRIES = "max_retries_per_page"
        private const val KEY_FONT = "editor_font"
        private const val KEY_TEXT_SIZE = "editor_text_size_sp"
        private const val KEY_OCR_LANGUAGE = "ocr_language"
        private const val KEY_PRESERVE_DIACRITICS = "preserve_diacritics"
        private const val KEY_PRESERVE_LAYOUT = "preserve_layout"
    }
}
