package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ImportedPdfInfo(
    val title: String,
    val originalFileName: String,
    val localPath: String,
    val pageCount: Int
)

sealed class PdfImportResult {
    data class Success(val info: ImportedPdfInfo) : PdfImportResult()
    data object PasswordProtected : PdfImportResult()
    data object EmptyPdf : PdfImportResult()
    data class Error(val message: String) : PdfImportResult()
}

/**
 * Internal-only PDF renderer. Converts pages strictly to JPEG byte arrays for Gemini OCR
 * and immediately recycles bitmaps. Never exposes rendered page images to the UI.
 */
class PdfPageRenderer(private val context: Context) {

    suspend fun importPdf(uri: Uri): PdfImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(uri) ?: "document.pdf"
        val cleanTitle = displayName
            .removeSuffix(".pdf")
            .removeSuffix(".PDF")
            .ifBlank { "دستاویز" }

        val pdfDir = File(context.filesDir, "pdfs").apply {
            if (!exists()) mkdirs()
        }
        val destFile = File(pdfDir, "pdf_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.pdf")

        try {
            val input = resolver.openInputStream(uri)
                ?: return@withContext PdfImportResult.Error("فائل تک رسائی ممکن نہیں ہوئی")
            input.use { stream ->
                FileOutputStream(destFile).use { out ->
                    stream.copyTo(out)
                }
            }

            if (!destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                return@withContext PdfImportResult.Error("منتخب فائل خالی ہے")
            }

            val pageCount = countPages(destFile)
            if (pageCount <= 0) {
                destFile.delete()
                return@withContext PdfImportResult.EmptyPdf
            }

            PdfImportResult.Success(
                ImportedPdfInfo(
                    title = cleanTitle,
                    originalFileName = displayName,
                    localPath = destFile.absolutePath,
                    pageCount = pageCount
                )
            )
        } catch (e: SecurityException) {
            destFile.delete()
            PdfImportResult.PasswordProtected
        } catch (e: Exception) {
            destFile.delete()
            PdfImportResult.Error(e.localizedMessage ?: "نامعلوم خرابی")
        }
    }

    private fun countPages(file: File): Int {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                return renderer.pageCount
            }
        }
    }

    /**
     * Renders a single 1-based page number to a JPEG byte array internally.
     * Bitmap is recycled immediately and never leaves this method.
     */
    suspend fun renderPageToJpegBytes(
        localPdfPath: String,
        pageNumberOneBased: Int,
        maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val file = File(localPdfPath)
        if (!file.exists()) {
            return@withContext Result.failure(IllegalStateException("پی ڈی ایف فائل فون پر موجود نہیں رہی"))
        }
        var bitmap: Bitmap? = null
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageIndex = pageNumberOneBased - 1
                    if (pageIndex < 0 || pageIndex >= renderer.pageCount) {
                        return@withContext Result.failure(
                            IndexOutOfBoundsException("صفحہ نمبر درست نہیں: $pageNumberOneBased")
                        )
                    }
                    renderer.openPage(pageIndex).use { page ->
                        val srcW = page.width.coerceAtLeast(1)
                        val srcH = page.height.coerceAtLeast(1)
                        val maxSrc = maxOf(srcW, srcH)
                        val scale = (maxDimensionPx.toFloat() / maxSrc.toFloat()).coerceIn(1.0f, 3.0f)
                        val targetW = (srcW * scale).toInt().coerceAtLeast(1)
                        val targetH = (srcH * scale).toInt().coerceAtLeast(1)

                        bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bitmap!!)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                        val out = ByteArrayOutputStream()
                        bitmap!!.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                        Result.success(out.toByteArray())
                    }
                }
            }
        } catch (e: OutOfMemoryError) {
            if (maxDimensionPx > 1200) {
                renderPageToJpegBytes(localPdfPath, pageNumberOneBased, 1200, 82)
            } else {
                Result.failure(RuntimeException("صفحہ پروسیس کرنے کے لیے میموری کم پڑ گئی"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            bitmap?.recycle()
            bitmap = null
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    companion object {
        private const val DEFAULT_MAX_DIMENSION_PX = 1850
        private const val DEFAULT_JPEG_QUALITY = 88
    }
}
