package com.example.domain

import android.content.Context
import android.net.Uri
import com.example.data.local.DocumentEntity
import com.example.data.local.ExportFormat
import com.example.data.local.OcrLanguage
import com.example.data.local.PageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure Kotlin exporter generating valid RTL TXT (UTF-8 BOM), DOCX (OpenXML biDi/rtl),
 * and EPUB 3.0 (page-progression-direction="rtl" + dir="rtl") files directly to a SAF Uri.
 */
class ExportManager(private val context: Context) {

    suspend fun export(
        uri: Uri,
        format: ExportFormat,
        document: DocumentEntity,
        pages: List<PageEntity>,
        includePageMarkers: Boolean,
        language: OcrLanguage = OcrLanguage.AUTO
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sortedPages = pages.sortedBy { it.pageNumber }
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("فائل لکھنے کے لیے نہیں کھل سکی")
            out.use { stream ->
                when (format) {
                    ExportFormat.TXT -> writeTxt(stream, document, sortedPages, includePageMarkers)
                    ExportFormat.DOCX -> writeDocx(stream, document, sortedPages, includePageMarkers, language)
                    ExportFormat.EPUB -> writeEpub(stream, document, sortedPages, includePageMarkers, language)
                }
            }
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) System.gc()
            com.example.data.local.CrashLogStore.recordError(context, "ExportManager.export(${format.name})", t)
            Result.failure(
                if (t is Exception) t
                else RuntimeException(t.localizedMessage ?: "ایکسپورٹ کے لیے میموری کم پڑ گئی", t)
            )
        }
    }

    private fun writeTxt(
        stream: OutputStream,
        document: DocumentEntity,
        pages: List<PageEntity>,
        includePageMarkers: Boolean
    ) {
        val rlm = "\u200F"
        val sb = StringBuilder()
        // UTF-8 BOM for proper recognition across editors
        sb.append('\uFEFF')
        sb.append(rlm).append(document.title).append("\r\n")
        sb.append(rlm).append("====================").append("\r\n\r\n")

        pages.forEachIndexed { idx, page ->
            val content = page.extractedText.trim()
            if (includePageMarkers) {
                sb.append(rlm).append("─── صفحہ ").append(page.pageNumber).append(" ───").append("\r\n")
            }
            if (content.isNotEmpty()) {
                content.lines().forEach { line ->
                    if (line.isBlank()) {
                        sb.append("\r\n")
                    } else {
                        sb.append(rlm).append(line.trimEnd()).append("\r\n")
                    }
                }
            } else {
                sb.append(rlm).append("[متن موجود نہیں]").append("\r\n")
            }
            if (idx < pages.lastIndex) {
                sb.append("\r\n")
            }
        }
        stream.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeDocx(
        stream: OutputStream,
        document: DocumentEntity,
        pages: List<PageEntity>,
        includePageMarkers: Boolean,
        language: OcrLanguage
    ) {
        val docxLocale = language.docxLocale
        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val docRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault>
      <w:rPr>
        <w:rFonts w:ascii="Noto Naskh Arabic" w:hAnsi="Noto Naskh Arabic" w:cs="Noto Naskh Arabic"/>
        <w:sz w:val="24"/>
        <w:szCs w:val="28"/>
        <w:rtl/>
        <w:lang w:val="$docxLocale" w:bidi="$docxLocale"/>
      </w:rPr>
    </w:rPrDefault>
    <w:pPrDefault>
      <w:pPr>
        <w:bidi/>
        <w:jc w:val="right"/>
        <w:spacing w:after="140" w:line="360" w:lineRule="auto"/>
      </w:pPr>
    </w:pPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
    <w:qFormat/>
    <w:pPr>
      <w:bidi/>
      <w:jc w:val="right"/>
    </w:pPr>
    <w:rPr>
      <w:rtl/>
      <w:lang w:bidi="$docxLocale"/>
    </w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:qFormat/>
    <w:pPr>
      <w:bidi/>
      <w:jc w:val="right"/>
      <w:spacing w:before="240" w:after="120"/>
    </w:pPr>
    <w:rPr>
      <w:b/>
      <w:bCs/>
      <w:sz w:val="36"/>
      <w:szCs w:val="40"/>
      <w:rtl/>
    </w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:qFormat/>
    <w:pPr>
      <w:bidi/>
      <w:jc w:val="right"/>
      <w:spacing w:before="200" w:after="100"/>
    </w:pPr>
    <w:rPr>
      <w:b/>
      <w:bCs/>
      <w:sz w:val="30"/>
      <w:szCs w:val="34"/>
      <w:rtl/>
    </w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="PageHeader">
    <w:name w:val="PageHeader"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr>
      <w:bidi/>
      <w:jc w:val="center"/>
      <w:spacing w:before="120" w:after="160"/>
    </w:pPr>
    <w:rPr>
      <w:b/>
      <w:bCs/>
      <w:color w:val="0F5C52"/>
      <w:sz w:val="22"/>
      <w:szCs w:val="24"/>
      <w:rtl/>
    </w:rPr>
  </w:style>
</w:styles>"""

        val bodyBuilder = StringBuilder()
        // Document title
        appendDocxParagraph(bodyBuilder, document.title, styleId = "Heading1", bold = true, fontSizeCs = 42, docxLocale = docxLocale)

        pages.forEachIndexed { idx, page ->
            if (includePageMarkers) {
                appendDocxParagraph(
                    bodyBuilder,
                    "صفحہ ${page.pageNumber}",
                    styleId = "PageHeader",
                    bold = true,
                    fontSizeCs = 24,
                    colorHex = "0F5C52",
                    center = true,
                    docxLocale = docxLocale
                )
            }

            val rawText = page.extractedText.trim()
            if (rawText.isEmpty()) {
                appendDocxParagraph(bodyBuilder, "[متن موجود نہیں]", colorHex = "777777", docxLocale = docxLocale)
            } else {
                rawText.replace("\r\n", "\n").lines().forEach { line ->
                    val trimmed = line.trim()
                    when {
                        trimmed.isEmpty() -> {
                            bodyBuilder.append("""<w:p><w:pPr><w:bidi/><w:jc w:val="right"/></w:pPr></w:p>""")
                        }
                        trimmed.startsWith("## ") -> {
                            appendDocxParagraph(
                                bodyBuilder,
                                trimmed.removePrefix("## ").trim(),
                                styleId = "Heading2",
                                bold = true,
                                fontSizeCs = 34,
                                docxLocale = docxLocale
                            )
                        }
                        trimmed.startsWith("# ") -> {
                            appendDocxParagraph(
                                bodyBuilder,
                                trimmed.removePrefix("# ").trim(),
                                styleId = "Heading1",
                                bold = true,
                                fontSizeCs = 38,
                                docxLocale = docxLocale
                            )
                        }
                        else -> {
                            appendDocxParagraph(bodyBuilder, trimmed, docxLocale = docxLocale)
                        }
                    }
                }
            }

            if (idx < pages.lastIndex) {
                bodyBuilder.append(
                    """<w:p><w:pPr><w:bidi/></w:pPr><w:r><w:br w:type="page"/></w:r></w:p>"""
                )
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyBuilder
    <w:sectPr>
      <w:bidi/>
      <w:pgSz w:w="11906" w:h="16838"/>
      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/>
    </w:sectPr>
  </w:body>
</w:document>"""

        ZipOutputStream(stream).use { zos ->
            putZipText(zos, "[Content_Types].xml", contentTypesXml)
            putZipText(zos, "_rels/.rels", relsXml)
            putZipText(zos, "word/_rels/document.xml.rels", docRelsXml)
            putZipText(zos, "word/styles.xml", stylesXml)
            putZipText(zos, "word/document.xml", documentXml)
        }
    }

    private fun appendDocxParagraph(
        sb: StringBuilder,
        text: String,
        styleId: String? = null,
        bold: Boolean = false,
        fontSizeCs: Int? = null,
        colorHex: String? = null,
        center: Boolean = false,
        docxLocale: String = "ur-PK"
    ) {
        val escaped = escapeXml(text)
        val jc = if (center) "center" else "right"
        sb.append("<w:p><w:pPr>")
        if (styleId != null) sb.append("""<w:pStyle w:val="$styleId"/>""")
        sb.append("""<w:bidi/><w:jc w:val="$jc"/></w:pPr>""")
        sb.append("<w:r><w:rPr>")
        sb.append("""<w:rFonts w:ascii="Noto Naskh Arabic" w:hAnsi="Noto Naskh Arabic" w:cs="Noto Naskh Arabic"/>""")
        if (bold) sb.append("<w:b/><w:bCs/>")
        if (fontSizeCs != null) sb.append("""<w:sz w:val="${(fontSizeCs - 2).coerceAtLeast(18)}"/><w:szCs w:val="$fontSizeCs"/>""")
        if (colorHex != null) sb.append("""<w:color w:val="$colorHex"/>""")
        sb.append("""<w:rtl/><w:lang w:val="$docxLocale" w:bidi="$docxLocale"/></w:rPr>""")
        sb.append("""<w:t xml:space="preserve">$escaped</w:t></w:r></w:p>""")
    }

    private fun writeEpub(
        stream: OutputStream,
        document: DocumentEntity,
        pages: List<PageEntity>,
        includePageMarkers: Boolean,
        language: OcrLanguage
    ) {
        val epubLang = language.epubLang
        val bookId = "urn:uuid:${UUID.randomUUID()}"
        val nowIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val escapedTitle = escapeXml(document.title)

        val containerXml = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""

        val styleCss = """@charset "utf-8";
html, body {
  direction: rtl;
  text-align: right;
  unicode-bidi: embed;
  font-family: "Noto Naskh Arabic", "Amiri", "Traditional Arabic", serif;
  line-height: 1.95;
  margin: 1.2em;
  color: #1c1917;
}
h1, h2, h3 {
  direction: rtl;
  text-align: right;
  line-height: 1.6;
  margin-top: 1.2em;
  margin-bottom: 0.6em;
  color: #0f5c52;
}
p {
  direction: rtl;
  text-align: right;
  margin: 0.65em 0;
}
.page-header {
  text-align: center;
  color: #0f5c52;
  font-size: 0.9em;
  border-bottom: 1px solid #cfc6b8;
  padding-bottom: 0.35em;
  margin-bottom: 1.2em;
}
nav ol {
  direction: rtl;
  text-align: right;
  padding-right: 1.4em;
}
"""

        val manifestItems = StringBuilder()
        val spineItems = StringBuilder()
        val navListItems = StringBuilder()
        val ncxNavPoints = StringBuilder()

        pages.forEachIndexed { idx, page ->
            val fileName = String.format(Locale.US, "page_%04d.xhtml", page.pageNumber)
            val id = String.format(Locale.US, "page_%04d", page.pageNumber)
            manifestItems.append("""    <item id="$id" href="$fileName" media-type="application/xhtml+xml"/>""").append("\n")
            spineItems.append("""    <itemref idref="$id"/>""").append("\n")
            navListItems.append("""        <li><a href="$fileName">صفحہ ${page.pageNumber}</a></li>""").append("\n")
            ncxNavPoints.append(
                """    <navPoint id="navPoint-${idx + 1}" playOrder="${idx + 1}">
      <navLabel><text>صفحہ ${page.pageNumber}</text></navLabel>
      <content src="$fileName"/>
    </navPoint>
"""
            )
        }

        val contentOpf = """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="BookId" xml:lang="$epubLang" dir="rtl">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="BookId">$bookId</dc:identifier>
    <dc:title>$escapedTitle</dc:title>
    <dc:language>$epubLang</dc:language>
    <dc:creator>متن نگار</dc:creator>
    <meta property="dcterms:modified">$nowIso</meta>
  </metadata>
  <manifest>
    <item id="style" href="style.css" media-type="text/css"/>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
$manifestItems  </manifest>
  <spine toc="ncx" page-progression-direction="rtl">
$spineItems  </spine>
</package>"""

        val navXhtml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$epubLang" lang="$epubLang" dir="rtl">
  <head>
    <meta charset="utf-8"/>
    <title>$escapedTitle</title>
    <link rel="stylesheet" type="text/css" href="style.css"/>
  </head>
  <body dir="rtl">
    <nav epub:type="toc" id="toc" dir="rtl">
      <h1>فہرستِ صفحات</h1>
      <ol>
$navListItems      </ol>
    </nav>
  </body>
</html>"""

        val tocNcx = """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="$bookId"/>
    <meta name="dtb:depth" content="1"/>
    <meta name="dtb:totalPageCount" content="${pages.size}"/>
    <meta name="dtb:maxPageNumber" content="${pages.size}"/>
  </head>
  <docTitle><text>$escapedTitle</text></docTitle>
  <navMap>
$ncxNavPoints  </navMap>
</ncx>"""

        ZipOutputStream(stream).use { zos ->
            // EPUB spec requires `mimetype` as the FIRST entry, uncompressed (STORED)
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimeBytes) }
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                this.crc = crc.value
            }
            zos.putNextEntry(mimeEntry)
            zos.write(mimeBytes)
            zos.closeEntry()

            putZipText(zos, "META-INF/container.xml", containerXml)
            putZipText(zos, "OEBPS/style.css", styleCss)
            putZipText(zos, "OEBPS/content.opf", contentOpf)
            putZipText(zos, "OEBPS/nav.xhtml", navXhtml)
            putZipText(zos, "OEBPS/toc.ncx", tocNcx)

            pages.forEach { page ->
                val fileName = String.format(Locale.US, "OEBPS/page_%04d.xhtml", page.pageNumber)
                val bodyHtml = buildPageXhtmlBody(page, includePageMarkers)
                val xhtml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$epubLang" lang="$epubLang" dir="rtl">
  <head>
    <meta charset="utf-8"/>
    <title>$escapedTitle - صفحہ ${page.pageNumber}</title>
    <link rel="stylesheet" type="text/css" href="style.css"/>
  </head>
  <body dir="rtl">
$bodyHtml  </body>
</html>"""
                putZipText(zos, fileName, xhtml)
            }
        }
    }

    private fun buildPageXhtmlBody(page: PageEntity, includePageMarkers: Boolean): String {
        val sb = StringBuilder()
        if (includePageMarkers) {
            sb.append("""    <div class="page-header">صفحہ ${page.pageNumber}</div>""").append("\n")
        }
        val raw = page.extractedText.trim()
        if (raw.isEmpty()) {
            sb.append("""    <p>[متن موجود نہیں]</p>""").append("\n")
            return sb.toString()
        }
        raw.replace("\r\n", "\n").lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> Unit
                trimmed.startsWith("## ") -> {
                    sb.append("    <h2>").append(escapeXml(trimmed.removePrefix("## ").trim())).append("</h2>\n")
                }
                trimmed.startsWith("# ") -> {
                    sb.append("    <h1>").append(escapeXml(trimmed.removePrefix("# ").trim())).append("</h1>\n")
                }
                else -> {
                    sb.append("    <p>").append(escapeXml(trimmed)).append("</p>\n")
                }
            }
        }
        return sb.toString()
    }

    private fun putZipText(zos: ZipOutputStream, entryName: String, content: String) {
        val bytes = content.toByteArray(Charsets.UTF_8)
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\t', '\n', '\r' -> sb.append(ch)
                else -> {
                    if (ch.code >= 0x20 || ch == '\n' || ch == '\r' || ch == '\t') {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }
}
