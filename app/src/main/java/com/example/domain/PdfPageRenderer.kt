package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.local.CrashLogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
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

    private val pdfLock = Any()

    suspend fun importPdf(uri: Uri): PdfImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(uri) ?: "document.pdf"
        val cleanTitle = displayName
            .removeSuffix(".pdf")
            .removeSuffix(".PDF")
            .trim()
            .ifBlank { "دستاویز" }

        val pdfDir = File(context.filesDir, "pdfs")
        if (!pdfDir.exists() && !pdfDir.mkdirs()) {
            return@withContext PdfImportResult.Error("ایپ اسٹوریج فولڈر تیار نہیں ہو سکا")
        }
        val destFile = File(pdfDir, "pdf_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.pdf")

        try {
            val copiedBytes = copyUriToFile(resolver, uri, destFile)
            if (copiedBytes <= 0L || !destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                return@withContext PdfImportResult.Error("منتخب فائل خالی ہے یا پڑھی نہیں جا سکی")
            }

            if (!hasPdfHeader(destFile)) {
                destFile.delete()
                return@withContext PdfImportResult.Error("منتخب فائل درست PDF فارمیٹ میں نہیں ہے")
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
        } catch (ce: CancellationException) {
            destFile.delete()
            throw ce
        } catch (e: SecurityException) {
            destFile.delete()
            CrashLogStore.recordError(context, "PdfPageRenderer.importPdf(SecurityException)", e)
            val msg = e.message.orEmpty()
            if (msg.contains("password", ignoreCase = true) || msg.contains("encrypt", ignoreCase = true)) {
                PdfImportResult.PasswordProtected
            } else {
                PdfImportResult.Error("فائل پڑھنے کی اجازت نہیں ملی۔ براہِ کرم فون کی میموری سے دوبارہ منتخب کریں۔")
            }
        } catch (oom: OutOfMemoryError) {
            destFile.delete()
            System.gc()
            CrashLogStore.recordError(context, "PdfPageRenderer.importPdf(OOM)", oom)
            PdfImportResult.Error("یہ PDF فائل امپورٹ کرنے کے لیے میموری کم پڑ گئی۔ چھوٹی فائل استعمال کریں۔")
        } catch (io: IOException) {
            destFile.delete()
            CrashLogStore.recordError(context, "PdfPageRenderer.importPdf(IOException)", io)
            val lower = io.message.orEmpty().lowercase()
            if ("password" in lower || "encrypt" in lower) {
                PdfImportResult.PasswordProtected
            } else {
                PdfImportResult.Error(io.localizedMessage ?: "PDF فائل پڑھنے میں خرابی پیش آئی")
            }
        } catch (t: Throwable) {
            destFile.delete()
            CrashLogStore.recordError(context, "PdfPageRenderer.importPdf", t)
            PdfImportResult.Error(
                t.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "PDF امپورٹ کرنے میں خرابی: ${t.javaClass.simpleName}"
            )
        }
    }

    private suspend fun copyUriToFile(
        resolver: android.content.ContentResolver,
        uri: Uri,
        destFile: File
    ): Long {
        val stream = runCatching { resolver.openInputStream(uri) }.getOrNull()
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L

        if (stream != null) {
            stream.use { input ->
                FileOutputStream(destFile).use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        total += read
                    }
                    out.flush()
                }
            }
            return total
        }

        // Fallback via ParcelFileDescriptor for providers that reject openInputStream
        val pfd = resolver.openFileDescriptor(uri, "r")
            ?: throw IOException("فائل تک رسائی ممکن نہیں ہوئی")
        pfd.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { input ->
                FileOutputStream(destFile).use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        total += read
                    }
                    out.flush()
                }
            }
        }
        return total
    }

    private fun hasPdfHeader(file: File): Boolean {
        return runCatching {
            val head = ByteArray(1024)
            val count = FileInputStream(file).use { it.read(head) }
            if (count < 4) return false
            val headerStr = String(head, 0, count, Charsets.ISO_8859_1)
            headerStr.contains("%PDF")
        }.getOrDefault(true)
    }

    private fun countPages(file: File): Int {
        synchronized(pdfLock) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    return renderer.pageCount
                }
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
            val bytes = synchronized(pdfLock) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val pageIndex = pageNumberOneBased - 1
                        if (pageIndex < 0 || pageIndex >= renderer.pageCount) {
                            throw IndexOutOfBoundsException("صفحہ نمبر درست نہیں: $pageNumberOneBased")
                        }
                        renderer.openPage(pageIndex).use { page ->
                            val srcW = page.width.coerceAtLeast(1)
                            val srcH = page.height.coerceAtLeast(1)
                            val maxSrc = maxOf(srcW, srcH)
                            // Allow downscaling oversized pages to avoid OutOfMemoryError
                            val scale = (maxDimensionPx.toFloat() / maxSrc.toFloat()).coerceIn(0.25f, 2.2f)
                            var targetW = (srcW * scale).toInt().coerceAtLeast(1)
                            var targetH = (srcH * scale).toInt().coerceAtLeast(1)

                            val pixels = targetW.toLong() * targetH.toLong()
                            if (pixels > MAX_BITMAP_PIXELS) {
                                val clampFactor = kotlin.math.sqrt(MAX_BITMAP_PIXELS.toDouble() / pixels.toDouble())
                                targetW = (targetW * clampFactor).toInt().coerceAtLeast(1)
                                targetH = (targetH * clampFactor).toInt().coerceAtLeast(1)
                            }

                            val created = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bitmap = created
                            val canvas = Canvas(created)
                            canvas.drawColor(Color.WHITE)
                            page.render(created, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val out = ByteArrayOutputStream()
                            val compressed = created.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                            if (!compressed) {
                                throw IOException("صفحہ JPEG تصویر میں محفوظ نہیں ہو سکا")
                            }
                            out.toByteArray()
                        }
                    }
                }
            }
            Result.success(bytes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            bitmap?.recycle()
            bitmap = null
            System.gc()
            CrashLogStore.recordError(context, "PdfPageRenderer.renderPage(OOM, dim=$maxDimensionPx)", oom)
            when {
                maxDimensionPx > 1150 -> renderPageToJpegBytes(localPdfPath, pageNumberOneBased, 1150, 82)
                maxDimensionPx > 850 -> renderPageToJpegBytes(localPdfPath, pageNumberOneBased, 850, 76)
                else -> Result.failure(RuntimeException("صفحہ پروسیس کرنے کے لیے میموری کم پڑ گئی"))
            }
        } catch (t: Throwable) {
            CrashLogStore.recordError(context, "PdfPageRenderer.renderPage(p=$pageNumberOneBased)", t)
            Result.failure(
                if (t is Exception) t
                else RuntimeException(t.localizedMessage ?: "صفحہ تصویر بنانے میں خرابی: ${t.javaClass.simpleName}", t)
            )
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
        private const val COPY_BUFFER_BYTES = 8 * 1024
        private const val DEFAULT_MAX_DIMENSION_PX = 1600
        private const val DEFAULT_JPEG_QUALITY = 85
        private const val MAX_BITMAP_PIXELS = 3_200_000L
    }
}
