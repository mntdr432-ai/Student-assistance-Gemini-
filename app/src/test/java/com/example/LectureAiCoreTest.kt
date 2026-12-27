package com.example

import com.example.data.local.AnswerSourceType
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerEntity
import com.example.data.local.StudyPageEntity
import com.example.domain.documents.DocxExporter
import com.example.domain.documents.StudyNotesSearchEngine
import com.example.domain.nlp.ArabicTextNormalizer
import com.example.domain.nlp.QuestionDetector
import com.example.domain.nlp.TranscriptMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class LectureAiCoreTest {

    @Test
    fun arabicNormalizer_stripsDiacriticsAndUnifiesHamzas() {
        val raw = "التَّعلُّمُ والإدراكُ وأهميةُ الذّكاءِ"
        val normalized = ArabicTextNormalizer.normalize(raw)
        assertEquals("التعلم والادراك واهميه الذكاء", normalized)
    }

    @Test
    fun questionDetector_detectsStandardAndIraqiQuestionsAndIgnoresNoise() {
        val text = "السلام عليكم شلونكم واضح الصوت. عرّف الذكاء الاصطناعي؟ اليوم راح نكمل الشرح. شنو الفرق بين التعلم والنضج؟"
        val questions = QuestionDetector.extractQuestionsFromText(text)
        assertTrue(questions.any { it.contains("الذكاء") })
        assertTrue(questions.any { it.contains("التعلم والنضج") })
        assertFalse(questions.any { it.contains("السلام عليكم") || it.contains("واضح الصوت") })
    }

    @Test
    fun transcriptMerger_removesChunkBoundaryOverlap() {
        val first = "اليوم نتحدث عن تعريف الذكاء في علم النفس"
        val second = "تعريف الذكاء في علم النفس هو القدرة على التكيف"
        val merged = TranscriptMerger.merge(first, second)
        assertEquals("اليوم نتحدث عن تعريف الذكاء في علم النفس هو القدرة على التكيف", merged)
    }

    @Test
    fun studyNotesSearchEngine_findsExactPageAndRejectsUnrelated() {
        val pages = listOf(
            StudyPageEntity(
                id = 1,
                documentId = 1,
                fileName = "علم_النفس.pdf",
                pageNumber = 12,
                heading = "مفهوم التعلم والنضج",
                contentText = "التعلم: هو تغير شبه دائم في سلوك الفرد نتيجة الخبرة والممارسة. أما النضج فهو نمو عضوي فطري داخلي.",
                normalizedText = ArabicTextNormalizer.normalize(
                    "التعلم: هو تغير شبه دائم في سلوك الفرد نتيجة الخبرة والممارسة. أما النضج فهو نمو عضوي فطري داخلي."
                ),
            ),
        )
        val match = StudyNotesSearchEngine.searchBestMatch("ما الفرق بين التعلم والنضج؟", pages)
        assertNotNull(match)
        assertEquals("علم_النفس.pdf", match?.fileName)
        assertEquals(12, match?.pageNumber)

        val noMatch = StudyNotesSearchEngine.searchBestMatch("اشرح نظرية النسبية لأينشتاين؟", pages)
        assertNull(noMatch)
    }

    @Test
    fun docxExporter_buildsValidOoxmlZipArchiveWithRtlArabicContent() {
        val lecture = LectureEntity(
            id = 1,
            title = "محاضرة علم النفس التربوي",
            subject = "علم النفس",
            durationMs = 125_000L,
            fullTranscript = "الذكاء قدرة عقلية عامة.\nالتعلم يرتبط بالخبرة والممارسة.",
        )
        val qas = listOf(
            QuestionAnswerEntity(
                id = 1,
                lectureId = 1,
                questionText = "عرّف الذكاء؟",
                normalizedKey = ArabicTextNormalizer.normalize("عرّف الذكاء؟"),
                sourceType = AnswerSourceType.STUDY_NOTE,
                shortAnswer = "الذكاء هو القدرة العامة على الفهم والتكيف.",
                sourceFileName = "مقدمة_علم_النفس.pdf",
                pageNumber = 5,
            ),
        )

        val bytes = DocxExporter.buildDocxBytes(lecture, qas)
        assertTrue(bytes.size > 500)

        val entryNames = mutableSetOf<String>()
        var docXml = ""
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                if (entry.name == "word/document.xml") {
                    docXml = zis.readBytes().toString(Charsets.UTF_8)
                }
                entry = zis.nextEntry
            }
        }
        assertTrue("[Content_Types].xml" in entryNames)
        assertTrue("word/document.xml" in entryNames)
        assertTrue("word/styles.xml" in entryNames)
        assertTrue(docXml.contains("محاضرة علم النفس التربوي"))
        assertTrue(docXml.contains("مقدمة_علم_النفس.pdf"))
        assertTrue(docXml.contains("<w:bidi/>"))
    }
}
