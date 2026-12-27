package com.example.domain.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.example.data.local.StudyDocumentEntity
import com.example.data.local.StudyPageEntity
import com.example.domain.nlp.ArabicTextNormalizer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

data class IndexedDocumentResult(
    val document: StudyDocumentEntity,
    val pages: List<StudyPageEntity>,
)

object StudyNotesIndexer {
    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBox(context: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    suspend fun indexDocument(context: Context, uri: Uri): IndexedDocumentResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val (displayName, sizeBytes) = resolveFileMetadata(context, uri)
        val mimeType = resolver.getType(uri).orEmpty().lowercase()
        val lowerName = displayName.lowercase()

        val isPdf = lowerName.endsWith(".pdf") || mimeType.contains("pdf")
        val isDocx = lowerName.endsWith(".docx") ||
            mimeType.contains("wordprocessingml") ||
            mimeType.contains("officedocument")

        if (!isPdf && !isDocx) {
            throw IllegalArgumentException("الصيغة غير مدعومة. يرجى اختيار ملف PDF أو DOCX فقط.")
        }

        val pages = resolver.openInputStream(uri)?.use { stream ->
            if (isPdf) {
                ensurePdfBox(context)
                extractPdfPages(stream, displayName)
            } else {
                extractDocxPages(stream, displayName)
            }
        } ?: throw IllegalStateException("تعذر فتح الملف المختار.")

        if (pages.isEmpty() || pages.all { it.contentText.isBlank() }) {
            throw IllegalStateException("لم يُعثر على نص قابل للقراءة داخل الملف. قد يكون الملف ممسوحاً ضوئياً كصور.")
        }

        val cleanTitle = displayName
            .removeSuffix(".pdf")
            .removeSuffix(".PDF")
            .removeSuffix(".docx")
            .removeSuffix(".DOCX")
            .trim()
            .ifBlank { displayName }

        val document = StudyDocumentEntity(
            title = cleanTitle,
            fileName = displayName,
            fileType = if (isPdf) "PDF" else "DOCX",
            uriString = uri.toString(),
            pageCount = pages.size,
            sizeBytes = sizeBytes,
            indexedAt = System.currentTimeMillis(),
        )
        IndexedDocumentResult(document = document, pages = pages)
    }

    private fun extractPdfPages(inputStream: InputStream, fileName: String): List<StudyPageEntity> {
        val results = mutableListOf<StudyPageEntity>()
        PDDocument.load(inputStream).use { doc ->
            val total = doc.numberOfPages
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
            }
            for (pageNum in 1..total) {
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val rawText = stripper.getText(doc).orEmpty().trim()
                if (rawText.isBlank()) continue
                val heading = detectHeading(rawText)
                results.add(
                    StudyPageEntity(
                        documentId = 0L,
                        fileName = fileName,
                        pageNumber = pageNum,
                        heading = heading,
                        contentText = rawText,
                        normalizedText = ArabicTextNormalizer.normalize(rawText),
                    ),
                )
            }
        }
        return results
    }

    private fun extractDocxPages(inputStream: InputStream, fileName: String): List<StudyPageEntity> {
        var documentXml: ByteArray? = null
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                    documentXml = zis.readBytes()
                    break
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val xmlBytes = documentXml
            ?: throw IllegalStateException("ملف Word غير صالح أو لا يحتوي على محتوى نصي.")

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(xmlBytes.inputStream(), "UTF-8")

        val pages = mutableListOf<StudyPageEntity>()
        val pageBuffer = StringBuilder()
        val paragraphBuffer = StringBuilder()
        var currentPageHeading = ""
        var currentPageNumber = 1
        var isHeadingParagraph = false
        var insideText = false
        var paragraphCountOnPage = 0

        fun flushParagraph() {
            val text = paragraphBuffer.toString().trim()
            paragraphBuffer.setLength(0)
            if (text.isNotEmpty()) {
                if (isHeadingParagraph && currentPageHeading.isBlank()) {
                    currentPageHeading = text.take(80)
                }
                if (pageBuffer.isNotEmpty()) pageBuffer.append('\n')
                pageBuffer.append(text)
                paragraphCountOnPage++
            }
            isHeadingParagraph = false
        }

        fun flushPage() {
            flushParagraph()
            val pageText = pageBuffer.toString().trim()
            pageBuffer.setLength(0)
            if (pageText.isNotEmpty()) {
                pages.add(
                    StudyPageEntity(
                        documentId = 0L,
                        fileName = fileName,
                        pageNumber = currentPageNumber,
                        heading = currentPageHeading.ifBlank { detectHeading(pageText) },
                        contentText = pageText,
                        normalizedText = ArabicTextNormalizer.normalize(pageText),
                    ),
                )
                currentPageNumber++
            }
            currentPageHeading = ""
            paragraphCountOnPage = 0
        }

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "w:t", "t" -> insideText = true
                        "w:pStyle", "pStyle" -> {
                            val styleVal = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                                ?: ""
                            if (styleVal.contains("Heading", ignoreCase = true) ||
                                styleVal.contains("Title", ignoreCase = true) ||
                                styleVal.contains("عنوان")
                            ) {
                                isHeadingParagraph = true
                            }
                        }
                        "w:br", "br" -> {
                            val type = parser.getAttributeValue(null, "w:type")
                                ?: parser.getAttributeValue(null, "type")
                            if (type == "page") {
                                flushPage()
                            } else {
                                paragraphBuffer.append('\n')
                            }
                        }
                        "w:lastRenderedPageBreak", "lastRenderedPageBreak" -> {
                            if (pageBuffer.length > 200) {
                                flushPage()
                            }
                        }
                        "w:tab", "tab" -> paragraphBuffer.append(' ')
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideText) {
                        paragraphBuffer.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "w:t", "t" -> insideText = false
                        "w:p", "p" -> {
                            flushParagraph()
                            // Fallback pagination for DOCX files without explicit page breaks
                            if (pageBuffer.length >= 1800 && paragraphCountOnPage >= 6) {
                                flushPage()
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        flushPage()
        return pages
    }

    private fun detectHeading(pageText: String): String {
        val firstLine = pageText.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.length in 3..90 }
            .orEmpty()
        return firstLine
    }

    private fun resolveFileMetadata(context: Context, uri: Uri): Pair<String, Long> {
        var name = "ملزمة_دراسية"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) {
                    name = cursor.getString(nameIndex) ?: name
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        return name to size
    }
}
