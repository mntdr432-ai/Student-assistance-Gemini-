package com.example.domain.nlp

object QuestionDetector {
    // Modern Standard Arabic + Iraqi dialect lecturer question triggers
    private val QUESTION_STARTERS = listOf(
        "عرف ", "عرفوا ", "عرفلي ", "ما تعريف", "شنو تعريف", "شنهو تعريف",
        "ما المقصود", "ما هو المقصود", "شنو المقصود", "شنو يعني", "شنهو يعني",
        "ما الفرق بين", "شنو الفرق بين", "ماهو الفرق", "قارن بين", "فرق بين",
        "علل ", "لماذا ", "ليش ", "ما سبب", "ما اسباب", "شنو سبب", "شنو اسباب",
        "عدد ", "اذكر ", "اشرح ", "وضح ", "بين ", "تكلم عن", "احجي عن", "صف ",
        "ما اهميه", "ما دور", "ما خصائص", "ما مميزات", "ما عيوب", "ما انواع",
        "ما اقسام", "ما مراحل", "ما شروط", "ما اهداف", "ما وظائف", "ما عوامل",
        "شنو انواع", "شنو خصائص", "شنو اهميه", "شلون ", "كيف ", "متي ", "اين ",
        "كم ", "شكم ", "هل ", "ايهما", "ما هي ", "ما هو ", "ماهي ", "ماهو ",
        "شيسوي", "شيفيد", "بيمن", "بشنو", "يا هو", "ياهو", "احسب", "اثبت",
        "اوجد", "برهن", "اعطي مثال", "انطيني مثال", "منو ", "من هو ", "من هي ",
    )

    private val SENTENCE_SPLIT_REGEX = Regex("[\\n\\r.؟?!؛;]+")
    private val CASUAL_NOISE_PATTERNS = listOf(
        "شلونكم", "شلونك", "سمعوني", "تسمعوني", "واضح الصوت", "اكو سؤال",
        "عندكم سؤال", "مفهوم لو لا", "فهمتوا", "وصلت الفكره", "ها طلاب",
        "السلام عليكم", "صباح الخير", "مساء الخير", "كيف حالكم", "هلو شباب",
        "اسمعوني زين", "المايك", "الشاشة واضحة", "الصوت واضح", "نسجل الحضور",
    )

    fun extractQuestionsFromText(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val found = mutableListOf<String>()

        // Split by punctuation while checking whether segment ended with '?' or '؟'
        var cursor = 0
        val matches = SENTENCE_SPLIT_REGEX.findAll(text)
        for (match in matches) {
            val rawSegment = text.substring(cursor, match.range.first).trim()
            val delimiter = match.value
            cursor = match.range.last + 1
            if (rawSegment.length < 6) continue
            val hasQuestionMark = delimiter.contains('؟') || delimiter.contains('?')
            if (isAcademicQuestion(rawSegment, hasQuestionMark)) {
                found.add(cleanQuestion(rawSegment, hasQuestionMark))
            }
        }
        // Check trailing text without punctuation
        if (cursor < text.length) {
            val tail = text.substring(cursor).trim()
            if (tail.length >= 6 && isAcademicQuestion(tail, tail.contains('؟') || tail.contains('?'))) {
                found.add(cleanQuestion(tail, tail.contains('؟') || tail.contains('?')))
            }
        }

        // Deduplicate within the same chunk
        return deduplicate(found)
    }

    fun isAcademicQuestion(segment: String, hasQuestionMark: Boolean): Boolean {
        val norm = ArabicTextNormalizer.normalize(segment)
        if (norm.length < 6) return false

        // Ignore classroom housekeeping / greetings
        if (CASUAL_NOISE_PATTERNS.any { norm.contains(ArabicTextNormalizer.normalize(it)) }) {
            return false
        }

        // Ignore very short fragments even with '?'
        val wordCount = norm.split(' ').count { it.isNotBlank() }
        if (wordCount < 2) return false

        if (QUESTION_STARTERS.any { norm.startsWith(it.trim()) || norm.contains(" $it") }) {
            return true
        }

        return hasQuestionMark && wordCount >= 3
    }

    fun isDuplicateOfAny(candidate: String, existingNormalizedKeys: List<String>, threshold: Double = 0.72): Boolean {
        val normCandidate = ArabicTextNormalizer.normalize(candidate)
        if (normCandidate.isBlank()) return true
        return existingNormalizedKeys.any { existing ->
            existing == normCandidate ||
                ArabicTextNormalizer.jaccardSimilarity(normCandidate, existing) >= threshold
        }
    }

    private fun cleanQuestion(segment: String, hadQuestionMark: Boolean): String {
        val trimmed = segment.trim().trim('،', ',', ':', '-', '–')
        return if (hadQuestionMark || trimmed.endsWith('؟') || trimmed.endsWith('?')) {
            if (trimmed.endsWith('؟')) trimmed else "$trimmed؟"
        } else {
            trimmed
        }
    }

    private fun deduplicate(list: List<String>): List<String> {
        val kept = mutableListOf<String>()
        val keys = mutableListOf<String>()
        for (q in list) {
            if (!isDuplicateOfAny(q, keys)) {
                kept.add(q)
                keys.add(ArabicTextNormalizer.normalize(q))
            }
        }
        return kept
    }
}
