package com.example

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.local.OcrRepository
import com.example.data.local.SecureSettingsStore
import com.example.data.remote.CloudSyncRepository
import com.example.data.remote.FirebaseGeminiOcrClient
import com.example.data.remote.GeminiOcrClient
import com.example.domain.ExportManager
import com.example.domain.OcrProcessor
import com.example.domain.PdfPageRenderer

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }
    val cloudSyncRepository: CloudSyncRepository by lazy { CloudSyncRepository(appContext) }
    val repository: OcrRepository by lazy {
        OcrRepository(
            dao = database.ocrDao(),
            cloudSync = cloudSyncRepository
        )
    }
    val settingsStore: SecureSettingsStore by lazy { SecureSettingsStore(appContext) }
    val pdfRenderer: PdfPageRenderer by lazy { PdfPageRenderer(appContext) }
    val firebaseGeminiClient: FirebaseGeminiOcrClient by lazy { FirebaseGeminiOcrClient() }
    val geminiClient: GeminiOcrClient by lazy { GeminiOcrClient() }
    val exportManager: ExportManager by lazy { ExportManager(appContext) }
    val ocrProcessor: OcrProcessor by lazy {
        OcrProcessor(
            repository = repository,
            pdfRenderer = pdfRenderer,
            firebaseGeminiClient = firebaseGeminiClient,
            geminiClient = geminiClient,
            settingsStore = settingsStore
        )
    }
}
