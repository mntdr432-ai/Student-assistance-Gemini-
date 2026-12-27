package com.example.domain.documents

import com.example.data.local.StudyPageEntity
import com.example.domain.nlp.ArabicTextNormalizer

data class StudyNoteMatch(
    val fileName: String,
    val pageNumber: Int,
    val heading: String,
    val shortAnswer: String,
    val supportingSnippet: String,
    val score: Double,
)

object StudyNotesSearchEngine {
    // Require meaningful keyword coverage so we never return weak/fabricated matches
    private const val MIN_CONFIDENCE_SCORE = 0.52

    fun searchBestMatch(question: String, pages: List<StudyPageEntity>): StudyNoteMatch? {
        return searchMatches(question, pages, maxResults = 1)
            .firstOrNull { it.score >= MIN_CONFIDENCE_SCORE }
    }

    fun searchMatches(
        query: String,
        pages: List<StudyPageEntity>,
        maxResults: Int = 5,
    ): List<StudyNoteMatch> {
        if (query.isBlank() || pages.isEmpty()) return emptyList()

        val rawKeywords = ArabicTextNormalizer.tokenizeKeywords(query)
        val normQuery = ArabicTextNormalizer.normalize(query)
        val coreTerms = rawKeywords.ifEmpty {
            normQuery.split(' ').filter { it.length >= 2 }
        }
        if (coreTerms.isEmpty()) return emptyList()

        // Group exact stems to avoid double-counting base + stripped prefix for the same concept
        val distinctBaseTerms = coreTerms.map { ArabicTextNormalizer.stripArabicPrefixes(it) }
            .filter { it.length >= 2 }
            .distinct()

        val scored = mutableListOf<StudyNoteMatch>()
        for (page in pages) {
            val normPage = page.normalizedText
            if (normPage.isBlank()) continue
            val normHeading = ArabicTextNormalizer.normalize(page.heading)

            var matchedTerms = 0
            var headingHits = 0
            var occurrenceScore = 0.0

            for (term in distinctBaseTerms) {
                val pattern = Regex("(^|\\s)و?ب?ل?ك?(ال)?${Regex.escape(term)}")
                val count = pattern.findAll(normPage).count()
                if (count > 0 || normPage.contains(term)) {
                    matchedTerms++
                    occurrenceScore += minOf(count.coerceAtLeast(1), 4) * 0.08
                    if (normHeading.contains(term)) {
                        headingHits++
                    }
                }
            }

            if (matchedTerms == 0) continue

            val coverage = matchedTerms.toDouble() / distinctBaseTerms.size.toDouble()
            val phraseBonus = if (normQuery.length >= 8 && normPage.contains(normQuery)) 0.35 else 0.0
            val headingBonus = (headingHits.toDouble() / distinctBaseTerms.size.toDouble()) * 0.20
            val definitionBonus = if (hasDefinitionCue(query) && hasDefinitionStructure(page.contentText)) 0.08 else 0.0

            val totalScore = (coverage * 0.72) + occurrenceScore.coerceAtMost(0.20) + phraseBonus + headingBonus + definitionBonus
            val snippet = extractBestSnippet(page.contentText, distinctBaseTerms)
            val shortAnswer = extractShortAnswer(snippet)

            if (snippet.isNotBlank()) {
                scored.add(
                    StudyNoteMatch(
                        fileName = page.fileName,
                        pageNumber = page.pageNumber,
                        heading = page.heading,
                        shortAnswer = shortAnswer,
                        supportingSnippet = snippet,
                        score = totalScore,
                    ),
                )
            }
        }

        return scored
            .sortedByDescending { it.score }
            .take(maxResults)
    }

    private fun extractBestSnippet(content: String, terms: List<String>): String {
        val segments = content
            .split(Regex("(?<=[.؟!\\n])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.length >= 8 }

        if (segments.isEmpty()) return content.take(360).trim()

        var bestIndex = 0
        var bestScore = -1
        for (i in segments.indices) {
            val normSeg = ArabicTextNormalizer.normalize(segments[i])
            val hits = terms.count { normSeg.contains(it) }
            val colonBonus = if (segments[i].contains(':') && hits > 0) 1 else 0
            val score = hits * 3 + colonBonus
            if (score > bestScore) {
                bestScore = score
                bestIndex = i
            }
        }

        val start = maxOf(0, bestIndex)
        val end = minOf(segments.size, bestIndex + 3)
        return segments.subList(start, end)
            .joinToString(" ")
            .take(520)
            .trim()
    }

    private fun extractShortAnswer(snippet: String): String {
        val firstSentence = snippet.split(Regex("[.\\n]"))
            .map { it.trim() }
            .firstOrNull { it.length >= 12 }
            ?: snippet
        return if (firstSentence.length <= 240) firstSentence else firstSentence.take(237).trimEnd() + "..."
    }

    private fun hasDefinitionCue(question: String): Boolean {
        val n = ArabicTextNormalizer.normalize(question)
        return n.contains("عرف") || n.contains("مقصود") || n.contains("يعني") || n.contains("مفهوم")
    }

    private fun hasDefinitionStructure(text: String): Boolean {
        return text.contains(":") || text.contains("هو ") || text.contains("هي ") || text.contains("بأنه") || text.contains("يعرف")
    }
}
