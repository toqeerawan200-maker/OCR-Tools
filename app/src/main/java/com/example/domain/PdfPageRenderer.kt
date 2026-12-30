package com.example.domain

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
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
import java.util.Locale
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
 * Internal-only document renderer supporting PDFs (including scanned, image-only, old, or quirky files)
 * and single-page images (JPG, PNG, WEBP). Converts pages strictly to JPEG byte arrays for Firebase AI
 * Logic OCR and immediately recycles bitmaps. Never exposes rendered page images to the UI.
 */
class PdfPageRenderer(private val context: Context) {

    private val pdfLock = Any()

    suspend fun importPdf(uri: Uri): PdfImportResult = importDocument(uri)

    suspend fun importDocument(uri: Uri): PdfImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawMime = runCatching { resolver.getType(uri)?.lowercase(Locale.US) }.getOrNull().orEmpty()
        val displayName = queryDisplayName(uri) ?: guessDefaultFileName(rawMime)
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)

        val cleanTitle = displayName
            .substringBeforeLast('.')
            .trim()
            .ifBlank { "دستاویز" }

        val targetDir = File(context.filesDir, "pdfs")
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return@withContext PdfImportResult.Error("ایپ اسٹوریج فولڈر تیار نہیں ہو سکا")
        }

        val initialExt = when {
            ext in SUPPORTED_IMAGE_EXTENSIONS -> ext
            rawMime == "image/jpeg" || rawMime == "image/jpg" -> "jpg"
            rawMime == "image/png" -> "png"
            rawMime == "image/webp" -> "webp"
            else -> "pdf"
        }
        val destFile = File(
            targetDir,
            "doc_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$initialExt"
        )

        try {
            val copiedBytes = copyUriToFile(resolver, uri, destFile)
            if (copiedBytes <= 0L || !destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                return@withContext PdfImportResult.Error("منتخب فائل خالی ہے یا پڑھی نہیں جا سکی")
            }

            val detectedImageExt = detectImageExtension(destFile)
            val isImage = detectedImageExt != null ||
                rawMime in SUPPORTED_IMAGE_MIME_TYPES ||
                ext in SUPPORTED_IMAGE_EXTENSIONS

            if (isImage && !hasPdfHeader(destFile)) {
                val finalFile = if (detectedImageExt != null && !destFile.name.endsWith(".$detectedImageExt")) {
                    val renamed = File(targetDir, destFile.nameWithoutExtension + ".$detectedImageExt")
                    if (destFile.renameTo(renamed)) renamed else destFile
                } else {
                    destFile
                }

                val bounds = readImageBounds(finalFile)
                if (bounds == null || bounds.first <= 0 || bounds.second <= 0) {
                    finalFile.delete()
                    return@withContext PdfImportResult.Error("منتخب تصویر خراب ہے یا کھولی نہیں جا سکی")
                }

                return@withContext PdfImportResult.Success(
                    ImportedPdfInfo(
                        title = cleanTitle,
                        originalFileName = displayName,
                        localPath = finalFile.absolutePath,
                        pageCount = 1
                    )
                )
            }

            // Treat as PDF (even old/damaged PDFs where %PDF may be offset)
            val hasHeader = hasPdfHeader(destFile)
            val pageCount = try {
                countPages(destFile)
            } catch (e: SecurityException) {
                destFile.delete()
                CrashLogStore.recordError(context, "PdfPageRenderer.countPages(SecurityException)", e)
                return@withContext PdfImportResult.PasswordProtected
            } catch (t: Throwable) {
                destFile.delete()
                CrashLogStore.recordError(context, "PdfPageRenderer.countPages", t)
                if (!hasHeader) {
                    return@withContext PdfImportResult.Error(
                        "منتخب فائل درست PDF یا تصویر (JPG, PNG, WEBP) نہیں ہے"
                    )
                }
                val lower = t.message.orEmpty().lowercase(Locale.US)
                if ("password" in lower || "encrypt" in lower) {
                    return@withContext PdfImportResult.PasswordProtected
                }
                return@withContext PdfImportResult.Error(
                    t.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "یہ PDF خراب یا ناقابلِ مطالعہ ہے"
                )
            }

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
            CrashLogStore.recordError(context, "PdfPageRenderer.importDocument(SecurityException)", e)
            val msg = e.message.orEmpty()
            if (msg.contains("password", ignoreCase = true) || msg.contains("encrypt", ignoreCase = true)) {
                PdfImportResult.PasswordProtected
            } else {
                PdfImportResult.Error("فائل پڑھنے کی اجازت نہیں ملی۔ براہِ کرم فون کی میموری سے دوبارہ منتخب کریں۔")
            }
        } catch (oom: OutOfMemoryError) {
            destFile.delete()
            System.gc()
            CrashLogStore.recordError(context, "PdfPageRenderer.importDocument(OOM)", oom)
            PdfImportResult.Error("یہ فائل امپورٹ کرنے کے لیے میموری کم پڑ گئی۔ چھوٹی فائل استعمال کریں۔")
        } catch (io: IOException) {
            destFile.delete()
            CrashLogStore.recordError(context, "PdfPageRenderer.importDocument(IOException)", io)
            val lower = io.message.orEmpty().lowercase(Locale.US)
            if ("password" in lower || "encrypt" in lower) {
                PdfImportResult.PasswordProtected
            } else {
                PdfImportResult.Error(io.localizedMessage ?: "فائل پڑھنے میں خرابی پیش آئی")
            }
        } catch (t: Throwable) {
            destFile.delete()
            CrashLogStore.recordError(context, "PdfPageRenderer.importDocument", t)
            PdfImportResult.Error(
                t.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "فائل امپورٹ کرنے میں خرابی: ${t.javaClass.simpleName}"
            )
        }
    }

    private suspend fun copyUriToFile(
        resolver: ContentResolver,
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
            val head = ByteArray(4096)
            val count = FileInputStream(file).use { it.read(head) }
            if (count < 4) return false
            val headerStr = String(head, 0, count, Charsets.ISO_8859_1)
            headerStr.contains("%PDF")
        }.getOrDefault(false)
    }

    private fun detectImageExtension(file: File): String? {
        return runCatching {
            val header = ByteArray(12)
            val read = FileInputStream(file).use { it.read(header) }
            if (read >= 3 &&
                header[0] == 0xFF.toByte() &&
                header[1] == 0xD8.toByte() &&
                header[2] == 0xFF.toByte()
            ) {
                return@runCatching "jpg"
            }
            if (read >= 8 &&
                header[0] == 0x89.toByte() &&
                header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() &&
                header[3] == 0x47.toByte() &&
                header[4] == 0x0D.toByte() &&
                header[5] == 0x0A.toByte() &&
                header[6] == 0x1A.toByte() &&
                header[7] == 0x0A.toByte()
            ) {
                return@runCatching "png"
            }
            if (read >= 12 &&
                header[0] == 'R'.code.toByte() &&
                header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() &&
                header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() &&
                header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() &&
                header[11] == 'P'.code.toByte()
            ) {
                return@runCatching "webp"
            }
            null
        }.getOrNull()
    }

    private fun readImageBounds(file: File): Pair<Int, Int>? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth to opts.outHeight
        }.getOrNull()
    }

    private fun isImageFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.US)
        if (ext in SUPPORTED_IMAGE_EXTENSIONS) return true
        return detectImageExtension(file) != null
    }

    private fun guessDefaultFileName(mime: String): String = when (mime) {
        "image/jpeg", "image/jpg" -> "image.jpg"
        "image/png" -> "image.png"
        "image/webp" -> "image.webp"
        else -> "document.pdf"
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
     * Renders a single 1-based page number (from a PDF or single-page image) to a JPEG byte array internally.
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
            return@withContext Result.failure(IllegalStateException("دستاویز کی فائل فون پر موجود نہیں رہی"))
        }
        if (isImageFile(file)) {
            return@withContext renderImageFileToJpegBytes(file, maxDimensionPx, jpegQuality)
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

    private suspend fun renderImageFileToJpegBytes(
        file: File,
        maxDimensionPx: Int,
        jpegQuality: Int
    ): Result<ByteArray> {
        var decoded: Bitmap? = null
        var flattened: Bitmap? = null
        return try {
            val sourceBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width.coerceAtLeast(1)
                    val h = info.size.height.coerceAtLeast(1)
                    val maxSide = maxOf(w, h)
                    if (maxSide > maxDimensionPx) {
                        val factor = maxDimensionPx.toFloat() / maxSide.toFloat()
                        decoder.setTargetSize(
                            (w * factor).toInt().coerceAtLeast(1),
                            (h * factor).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                val bounds = readImageBounds(file)
                    ?: return Result.failure(IOException("تصویر پڑھنے میں خرابی پیش آئی"))
                var sample = 1
                val maxSide = maxOf(bounds.first, bounds.second)
                while (maxSide / (sample * 2) >= maxDimensionPx) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                    ?: return Result.failure(IOException("تصویر کھولی نہیں جا سکی"))
            }
            decoded = sourceBitmap

            // Flatten onto a crisp white background so transparent PNG/WEBP images transcribe reliably
            val outW = sourceBitmap.width.coerceAtLeast(1)
            val outH = sourceBitmap.height.coerceAtLeast(1)
            val whiteBg = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            flattened = whiteBg
            val canvas = Canvas(whiteBg)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(sourceBitmap, 0f, 0f, null)

            val out = ByteArrayOutputStream()
            val compressed = whiteBg.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            if (!compressed) {
                return Result.failure(IOException("تصویر OCR کے لیے تیار نہیں ہو سکی"))
            }
            Result.success(out.toByteArray())
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            decoded?.recycle(); decoded = null
            flattened?.recycle(); flattened = null
            System.gc()
            CrashLogStore.recordError(context, "PdfPageRenderer.renderImage(OOM, dim=$maxDimensionPx)", oom)
            when {
                maxDimensionPx > 1150 -> renderImageFileToJpegBytes(file, 1150, 82)
                maxDimensionPx > 850 -> renderImageFileToJpegBytes(file, 850, 76)
                else -> Result.failure(RuntimeException("تصویر پروسیس کرنے کے لیے میموری کم پڑ گئی"))
            }
        } catch (t: Throwable) {
            CrashLogStore.recordError(context, "PdfPageRenderer.renderImage", t)
            Result.failure(
                if (t is Exception) t
                else RuntimeException(t.localizedMessage ?: "تصویر پڑھنے میں خرابی: ${t.javaClass.simpleName}", t)
            )
        } finally {
            if (flattened != null && !flattened.isRecycled) flattened.recycle()
            if (decoded != null && !decoded.isRecycled && decoded !== flattened) decoded.recycle()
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
        private const val DEFAULT_JPEG_QUALITY = 86
        private const val MAX_BITMAP_PIXELS = 3_200_000L

        private val SUPPORTED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val SUPPORTED_IMAGE_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )
    }
}
