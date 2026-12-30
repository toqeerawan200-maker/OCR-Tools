package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CrashLogStore
import com.example.domain.PdfImportResult
import com.example.domain.PdfPageRenderer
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
}
