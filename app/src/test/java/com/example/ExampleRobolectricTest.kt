package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CrashLogStore
import com.example.data.local.OcrConstants
import com.example.domain.PdfImportResult
import com.example.domain.PdfPageRenderer
import android.graphics.Bitmap
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `crash log stores reads and clears stack trace`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CrashLogStore.clearLog(context)
    assertEquals("", CrashLogStore.readLog(context))

    val sampleError = OutOfMemoryError("Simulated PDF OOM")
    CrashLogStore.recordError(context, "UnitTest.PDF", sampleError)

    val saved = CrashLogStore.readLog(context)
    assertTrue("Expected exception name in crash log", saved.contains("OutOfMemoryError"))
    assertTrue("Expected source tag in crash log", saved.contains("UnitTest.PDF"))
    assertTrue("Expected message in crash log", saved.contains("Simulated PDF OOM"))

    assertTrue(CrashLogStore.clearLog(context))
    assertFalse(CrashLogStore.readLog(context).isNotBlank())
  }

  @Test
  fun `importPdf rejects non pdf file gracefully without crashing`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val fakeFile = File(context.cacheDir, "fake_sample.pdf").apply {
      writeText("not a real pdf header")
    }
    try {
      val renderer = PdfPageRenderer(context)
      val result = renderer.importPdf(Uri.fromFile(fakeFile))
      assertTrue("Expected PdfImportResult.Error, got $result", result is PdfImportResult.Error)
    } finally {
      fakeFile.delete()
    }
  }

  @Test
  fun `low text detection flags empty and short output`() {
    assertTrue(OcrConstants.isLowTextExtraction(""))
    assertTrue(OcrConstants.isLowTextExtraction("   \n  "))
    assertTrue(OcrConstants.isLowTextExtraction("صفحہ ۱"))
    assertTrue(OcrConstants.isLowTextExtraction("یہ مختصر متن ہے"))
    assertFalse(
      OcrConstants.isLowTextExtraction(
        "یہ ایک مکمل اردو پیراگراف ہے جس میں کافی الفاظ اور جملے موجود ہیں تاکہ OCR درست سمجھا جائے۔"
      )
    )
  }

  @Test
  fun `importDocument accepts png image as single page document`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pngFile = File(context.cacheDir, "sample_page.png")
    val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
    try {
      pngFile.outputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
      }
      val renderer = PdfPageRenderer(context)
      val result = renderer.importDocument(Uri.fromFile(pngFile))
      assertTrue("Expected PdfImportResult.Success, got $result", result is PdfImportResult.Success)
      val info = (result as PdfImportResult.Success).info
      assertEquals(1, info.pageCount)
      File(info.localPath).delete()
    } finally {
      bitmap.recycle()
      pngFile.delete()
    }
  }
}
