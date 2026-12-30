package com.example.data.local

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persists uncaught exceptions and caught fatal errors (e.g. OutOfMemoryError during PDF import)
 * to a plain text file in internal app storage so users can inspect, copy, or clear them in Settings.
 */
object CrashLogStore {
    private const val TAG = "CrashLogStore"
    private const val FILE_NAME = "crash_log.txt"
    private const val MAX_LOG_CHARS = 120_000

    @Volatile
    private var installed = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    private val fileLock = Any()

    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        synchronized(this) {
            if (installed) return
            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    appendEntry(
                        context = appContext,
                        label = "UNCAUGHT EXCEPTION",
                        threadName = thread.name,
                        throwable = throwable
                    )
                } catch (ignored: Throwable) {
                    // Never block or throw inside the uncaught exception handler
                } finally {
                    previousHandler?.uncaughtException(thread, throwable)
                }
            }
            installed = true
        }
    }

    fun recordError(context: Context, source: String, throwable: Throwable) {
        runCatching {
            appendEntry(
                context = context.applicationContext,
                label = "ERROR ($source)",
                threadName = Thread.currentThread().name,
                throwable = throwable
            )
        }
    }

    private fun logFile(context: Context): File = File(context.filesDir, FILE_NAME)

    private fun appendEntry(
        context: Context,
        label: String,
        threadName: String,
        throwable: Throwable
    ) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        val stackWriter = StringWriter()
        throwable.printStackTrace(PrintWriter(stackWriter))
        val entry = buildString {
            appendLine("========================================")
            appendLine("Type: $label")
            appendLine("Time: $timestamp")
            appendLine("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: $threadName")
            appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
            appendLine("----------------------------------------")
            appendLine(stackWriter.toString().trimEnd())
            appendLine()
        }

        synchronized(fileLock) {
            val file = logFile(context)
            val existing = if (file.exists()) {
                runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
            } else ""
            val combined = (entry + existing).take(MAX_LOG_CHARS)
            FileOutputStream(file, false).use { out ->
                out.write(combined.toByteArray(Charsets.UTF_8))
                out.flush()
                runCatching { out.fd.sync() }
            }
        }
        Log.e(TAG, "$label recorded to $FILE_NAME: ${throwable.javaClass.simpleName}: ${throwable.message}")
    }

    fun readLog(context: Context): String {
        synchronized(fileLock) {
            val file = logFile(context.applicationContext)
            if (!file.exists()) return ""
            return runCatching { file.readText(Charsets.UTF_8).trim() }.getOrDefault("")
        }
    }

    fun clearLog(context: Context): Boolean {
        synchronized(fileLock) {
            val file = logFile(context.applicationContext)
            return if (file.exists()) {
                runCatching { file.delete() }.getOrDefault(false)
            } else true
        }
    }
}
