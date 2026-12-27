package com.example.domain.nlp

object TranscriptMerger {
    /**
     * Appends [nextChunk] to [existingTranscript] chronologically while preventing
     * duplicated overlapping words/phrases across chunk boundaries.
     */
    fun merge(existingTranscript: String, nextChunk: String): String {
        val cleanNext = nextChunk.trim()
        if (cleanNext.isBlank()) return existingTranscript.trim()
        val cleanExisting = existingTranscript.trim()
        if (cleanExisting.isBlank()) return cleanNext

        // Check exact trailing sentence duplication
        val existingNorm = ArabicTextNormalizer.normalize(cleanExisting)
        val nextNorm = ArabicTextNormalizer.normalize(cleanNext)
        if (existingNorm.endsWith(nextNorm) && nextNorm.length >= 12) {
            return cleanExisting
        }

        val existingWords = cleanExisting.split(Regex("\\s+")).filter { it.isNotBlank() }
        val nextWords = cleanNext.split(Regex("\\s+")).filter { it.isNotBlank() }

        val maxOverlap = minOf(12, existingWords.size, nextWords.size)
        var overlapCount = 0
        for (k in maxOverlap downTo 2) {
            val suffix = existingWords.takeLast(k).joinToString(" ") { ArabicTextNormalizer.normalize(it) }
            val prefix = nextWords.take(k).joinToString(" ") { ArabicTextNormalizer.normalize(it) }
            if (suffix == prefix && suffix.isNotBlank()) {
                overlapCount = k
                break
            }
        }

        val remainder = if (overlapCount > 0) {
            nextWords.drop(overlapCount).joinToString(" ")
        } else {
            cleanNext
        }

        if (remainder.isBlank()) return cleanExisting
        val separator = if (cleanExisting.endsWith(".") || cleanExisting.endsWith("؟") || cleanExisting.endsWith("\n")) {
            "\n"
        } else {
            " "
        }
        return "$cleanExisting$separator$remainder"
    }

    fun mergeAll(chunks: List<String>): String {
        var merged = ""
        for (chunk in chunks) {
            merged = merge(merged, chunk)
        }
        return merged
    }
}
