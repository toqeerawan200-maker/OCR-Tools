package com.example.data.local

object OcrConstants {
    // Exact OCR prompt requested by the user
    const val OCR_PROMPT =
        "Transcribe this page exactly in its original language (Urdu, Arabic, Persian). " +
            "Do not translate, correct or add anything. Keep headings, paragraphs and footnotes. " +
            "Mark unreadable words as [؟]. Output only the text."

    const val FIREBASE_DEFAULT_MODEL = "gemini-4-hydrogen"
    const val FIREBASE_FALLBACK_MODEL = "gemini-3.5-flash-lite"
    const val REST_DEFAULT_MODEL = "gemini-2.5-flash"
    const val DEFAULT_MODEL = FIREBASE_DEFAULT_MODEL

    val FIREBASE_SUPPORTED_MODELS: List<ModelOption> = listOf(
        ModelOption(
            id = "gemini-4-hydrogen",
            labelUr = "جیمنائی 4 ہائیڈروجن (تجویز کردہ)",
            descUr = "اردو، عربی اور فارسی OCR، سرخیوں اور حواشی کے لیے نہایت درست اور تیز"
        ),
        ModelOption(
            id = "gemini-3.5-flash-lite",
            labelUr = "جیمنائی 3.5 فلیش لائٹ",
            descUr = "سب سے تیز رفتار اور زیادہ صفحات والی کتابوں کے لیے بہترین"
        ),
        ModelOption(
            id = "gemini-3.8-flash",
            labelUr = "جیمنائی 3.8 فلیش",
            descUr = "پیچیدہ نستعلیق اور پرانے نسخوں کے لیے اعلیٰ درستگی"
        )
    )

    val FIREBASE_SUPPORTED_MODEL_IDS: Set<String> =
        FIREBASE_SUPPORTED_MODELS.map { it.id }.toSet()

    val REST_API_MODELS: List<ModelOption> = listOf(
        ModelOption(
            id = "gemini-2.5-flash",
            labelUr = "جیمنائی 2.5 فلیش (تجویز کردہ)",
            descUr = "ذاتی API کلید کے ساتھ اردو، عربی اور فارسی OCR کے لیے تیز اور درست"
        ),
        ModelOption(
            id = "gemini-2.5-flash-lite",
            labelUr = "جیمنائی 2.5 فلیش لائٹ",
            descUr = "سب سے تیز رفتار اور کم خرچ آپشن"
        ),
        ModelOption(
            id = "gemini-2.5-pro",
            labelUr = "جیمنائی 2.5 پرو",
            descUr = "پیچیدہ نستعلیق اور پرانے نسخوں کے لیے اعلیٰ درستگی"
        )
    )

    val RECOMMENDED_MODELS: List<ModelOption> = FIREBASE_SUPPORTED_MODELS

    fun buildOcrPrompt(
        language: OcrLanguage = OcrLanguage.AUTO,
        preserveDiacritics: Boolean = false,
        preserveLayout: Boolean = true
    ): String {
        if (language == OcrLanguage.AUTO && !preserveDiacritics && preserveLayout) {
            return OCR_PROMPT
        }

        val langScope = when (language) {
            OcrLanguage.AUTO -> "in its original language (Urdu, Arabic, Persian)"
            OcrLanguage.URDU ->
                "in Urdu, preserving exact Urdu letters (such as پ، چ، ژ، گ، ٹ، ڈ، ڑ، ں، ہ، ے) and Nastaliq/Naskh punctuation"
            OcrLanguage.ARABIC ->
                "in Arabic, preserving exact hamza forms (أ، إ، آ، ؤ، ئ، ء), taa marbuta (ة), and alif maqsura (ى)"
            OcrLanguage.PERSIAN ->
                "in Persian (Farsi), preserving exact Persian letters (پ، چ، ژ، گ، ک، ی) and half-spaces (ZWNJ)"
        }

        val layoutRule = if (preserveLayout) {
            "Keep headings, paragraphs and footnotes."
        } else {
            "Output clean flowing right-to-left paragraphs without heading or footnote markers."
        }

        val diacriticsRule = if (preserveDiacritics) {
            " Preserve all visible diacritics/harakaat/eerab exactly as printed."
        } else {
            ""
        }

        return "Transcribe this page exactly $langScope. " +
            "Do not translate, correct or add anything. " +
            layoutRule +
            diacriticsRule +
            " Mark unreadable words as [؟]. Output only the text."
    }

    /**
     * Removes accidental markdown fences and normalizes line endings while strictly
     * preserving RTL script characters, headings, footnotes, and [؟] markers.
     */
    fun normalizeRtlExtraction(raw: String): String {
        var cleaned = raw.removePrefix("\uFEFF").replace("\r\n", "\n").trim()
        if (cleaned.startsWith("```")) {
            val firstNewline = cleaned.indexOf('\n')
            if (firstNewline != -1) {
                cleaned = cleaned.substring(firstNewline + 1)
            }
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.removeSuffix("```")
            }
        }
        return cleaned.trim()
    }
}

enum class OcrLanguage(
    val code: String,
    val docxLocale: String,
    val epubLang: String
) {
    AUTO("auto", "ur-PK", "ur"),
    URDU("ur", "ur-PK", "ur"),
    ARABIC("ar", "ar-SA", "ar"),
    PERSIAN("fa", "fa-IR", "fa")
}

data class ModelOption(
    val id: String,
    val labelUr: String,
    val descUr: String = ""
)

enum class DocumentStatus {
    PENDING,
    PROCESSING,
    RATE_LIMITED,
    PAUSED,
    COMPLETED,
    COMPLETED_WITH_ERRORS
}

enum class PageStatus {
    PENDING,
    PROCESSING,
    RATE_LIMITED,
    COMPLETED,
    FAILED
}

enum class EditorFont {
    NASKH,
    NASTALIQ
}

enum class ExportFormat(val extension: String, val mimeType: String) {
    TXT("txt", "text/plain"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    EPUB("epub", "application/epub+zip")
}

enum class PageFilter {
    ALL,
    COMPLETED,
    PENDING,
    FAILED
}

data class SettingsState(
    val useCustomApiKey: Boolean = false,
    val hasApiKey: Boolean = false,
    val selectedModel: String = OcrConstants.FIREBASE_DEFAULT_MODEL,
    val fetchedModels: List<String> = emptyList(),
    val delayBetweenPagesSec: Int = 2,
    val maxRetriesPerPage: Int = 3,
    val editorFont: EditorFont = EditorFont.NASKH,
    val editorTextSizeSp: Int = 18,
    val ocrLanguage: OcrLanguage = OcrLanguage.AUTO,
    val preserveDiacritics: Boolean = false,
    val preserveLayout: Boolean = true
) {
    val isReadyForOcr: Boolean
        get() = !useCustomApiKey || hasApiKey

    val effectiveOcrPrompt: String
        get() = OcrConstants.buildOcrPrompt(
            language = ocrLanguage,
            preserveDiacritics = preserveDiacritics,
            preserveLayout = preserveLayout
        )
}
