package com.example.domain.documents

import android.content.Context
import android.net.Uri
import com.example.data.local.AnswerSourceType
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a genuine, Word-compatible OOXML (.docx) file with full Arabic RTL formatting.
 * Works completely offline with zero external libraries.
 */
object DocxExporter {
    suspend fun exportToUri(
        context: Context,
        targetUri: Uri,
        lecture: LectureEntity,
        qas: List<QuestionAnswerEntity>,
    ) = withContext(Dispatchers.IO) {
        val bytes = buildDocxBytes(lecture, qas)
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("تعذر الكتابة إلى المسار المختار.")
    }

    suspend fun exportToCacheFile(
        context: Context,
        lecture: LectureEntity,
        qas: List<QuestionAnswerEntity>,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val safeName = lecture.title
            .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "lecture_${lecture.id}" }
        val file = File(dir, "$safeName.docx")
        file.outputStream().use { out ->
            out.write(buildDocxBytes(lecture, qas))
            out.flush()
        }
        file
    }

    fun buildDocxBytes(lecture: LectureEntity, qas: List<QuestionAnswerEntity>): ByteArray {
        val baos = ByteArrayOutputStream()
        writeDocxZip(baos, lecture, qas)
        return baos.toByteArray()
    }

    private fun writeDocxZip(
        outputStream: OutputStream,
        lecture: LectureEntity,
        qas: List<QuestionAnswerEntity>,
    ) {
        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

        val rootRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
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
        <w:rFonts w:ascii="Cairo" w:hAnsi="Cairo" w:cs="Cairo"/>
        <w:sz w:val="24"/>
        <w:szCs w:val="24"/>
        <w:rtl/>
        <w:lang w:val="ar-IQ" w:bidi="ar-IQ"/>
      </w:rPr>
    </w:rPrDefault>
    <w:pPrDefault>
      <w:pPr>
        <w:bidi/>
        <w:jc w:val="right"/>
        <w:spacing w:after="120" w:line="320" w:lineRule="auto"/>
      </w:pPr>
    </w:pPrDefault>
  </w:docDefaults>
</w:styles>"""

        val documentXml = buildDocumentXml(lecture, qas)

        ZipOutputStream(outputStream).use { zip ->
            addZipEntry(zip, "[Content_Types].xml", contentTypesXml)
            addZipEntry(zip, "_rels/.rels", rootRelsXml)
            addZipEntry(zip, "word/_rels/document.xml.rels", docRelsXml)
            addZipEntry(zip, "word/styles.xml", stylesXml)
            addZipEntry(zip, "word/document.xml", documentXml)
        }
    }

    private fun addZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildDocumentXml(lecture: LectureEntity, qas: List<QuestionAnswerEntity>): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val formattedDate = dateFormat.format(Date(lecture.startedAt))
        val durationText = formatDuration(lecture.durationMs)

        val body = StringBuilder()

        // Title
        body.append(rtlParagraph(lecture.title, sizeHalfPt = 40, bold = true, color = "0B4F4A", spaceAfter = 100))
        if (lecture.subject.isNotBlank()) {
            body.append(rtlParagraph("المادة: ${lecture.subject}", sizeHalfPt = 26, bold = true, color = "4B605D", spaceAfter = 60))
        }
        body.append(rtlParagraph("التاريخ: $formattedDate  |  المدة: $durationText", sizeHalfPt = 22, bold = false, color = "667775", spaceAfter = 220))

        // Transcript Section
        body.append(rtlParagraph("أولاً: التفريغ النصي للمحاضرة", sizeHalfPt = 30, bold = true, color = "0B4F4A", spaceAfter = 140))

        val transcriptParagraphs = lecture.fullTranscript
            .split(Regex("\\n+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (transcriptParagraphs.isEmpty()) {
            body.append(rtlParagraph("لا يوجد تفريغ نصي محفوظ لهذه المحاضرة بعد.", sizeHalfPt = 24, bold = false, color = "777777", spaceAfter = 160))
        } else {
            for (para in transcriptParagraphs) {
                body.append(rtlParagraph(para, sizeHalfPt = 24, bold = false, color = "10201E", spaceAfter = 120))
            }
        }

        // Q&A Section
        if (qas.isNotEmpty()) {
            body.append(rtlParagraph("", sizeHalfPt = 20, bold = false, color = "000000", spaceAfter = 120))
            body.append(rtlParagraph("ثانياً: أسئلة المحاضر وإجاباتها", sizeHalfPt = 30, bold = true, color = "0B4F4A", spaceAfter = 140))

            qas.forEachIndexed { index, qa ->
                val sourceLabel = when (qa.sourceType) {
                    AnswerSourceType.STUDY_NOTE -> {
                        val file = qa.sourceFileName.orEmpty().ifBlank { "ملزمة الطالب" }
                        val page = qa.pageNumber?.let { " - صفحة $it" }.orEmpty()
                        "المصدر: من الملزمة ($file$page)"
                    }
                    AnswerSourceType.AI_ASSISTANT -> "المصدر: مساعد الذكاء الاصطناعي (خارج الملزمة)"
                    else -> "المصدر: بانتظار الإجابة"
                }

                body.append(rtlParagraph("${index + 1}. السؤال: ${qa.questionText}", sizeHalfPt = 26, bold = true, color = "083936", spaceAfter = 60))
                if (qa.shortAnswer.isNotBlank()) {
                    body.append(rtlParagraph("الإجابة: ${qa.shortAnswer}", sizeHalfPt = 24, bold = false, color = "10201E", spaceAfter = 50))
                }
                if (qa.detailedExplanation.isNotBlank() && qa.detailedExplanation != qa.shortAnswer) {
                    body.append(rtlParagraph("شرح إضافي: ${qa.detailedExplanation}", sizeHalfPt = 22, bold = false, color = "2F3F3D", spaceAfter = 50))
                }
                if (!qa.supportingSnippet.isNullOrBlank()) {
                    body.append(rtlParagraph("النص الداعم من الملزمة: \"${qa.supportingSnippet}\"", sizeHalfPt = 22, bold = false, color = "4B605D", spaceAfter = 50))
                }
                val sourceColor = if (qa.sourceType == AnswerSourceType.STUDY_NOTE) "167A4B" else "C68416"
                body.append(rtlParagraph(sourceLabel, sizeHalfPt = 20, bold = true, color = sourceColor, spaceAfter = 180))
            }
        }

        // Footer
        body.append(rtlParagraph("تم إنشاء هذا الملف بواسطة تطبيق مساعد المحاضرة – LectureAI", sizeHalfPt = 18, bold = false, color = "889997", spaceAfter = 40))

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $body
    <w:sectPr>
      <w:bidi/>
      <w:pgSz w:w="11906" w:h="16838"/>
      <w:pgMar w:top="1080" w:right="1080" w:bottom="1080" w:left="1080"/>
    </w:sectPr>
  </w:body>
</w:document>"""
    }

    private fun rtlParagraph(
        text: String,
        sizeHalfPt: Int,
        bold: Boolean,
        color: String,
        spaceAfter: Int,
    ): String {
        val escaped = escapeXml(text)
        val boldTag = if (bold) "<w:b/><w:bCs/>" else ""
        return """
    <w:p>
      <w:pPr>
        <w:bidi/>
        <w:jc w:val="right"/>
        <w:spacing w:after="$spaceAfter" w:line="300" w:lineRule="auto"/>
      </w:pPr>
      <w:r>
        <w:rPr>
          <w:rFonts w:ascii="Cairo" w:hAnsi="Cairo" w:cs="Cairo"/>
          $boldTag
          <w:color w:val="$color"/>
          <w:sz w:val="$sizeHalfPt"/>
          <w:szCs w:val="$sizeHalfPt"/>
          <w:rtl/>
          <w:lang w:val="ar-IQ" w:bidi="ar-IQ"/>
        </w:rPr>
        <w:t xml:space="preserve">$escaped</w:t>
      </w:r>
    </w:p>"""
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }
}
