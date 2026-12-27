package com.example.domain.nlp

object ArabicTextNormalizer {
    private val DIACRITICS_REGEX = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val TATWEEL_REGEX = Regex("\\u0640+")
    private val NON_WORD_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val STOP_WORDS = setOf(
        "في", "من", "الي", "على", "عن", "مع", "هذا", "هذه", "ذلك", "تلك",
        "التي", "الذي", "الذين", "ما", "هو", "هي", "هم", "ان", "او", "و",
        "لا", "نعم", "قد", "كان", "كانت", "يكون", "تكون", "فيما", "بين",
        "كل", "بعض", "غير", "عند", "بعد", "قبل", "حتي", "لكن", "لانه",
        "يعني", "شنو", "شنهو", "ليش", "شلون", "اكو", "ماكو", "هسه", "بس",
        "عرف", "اشرح", "اذكر", "وضح", "عدد", "علل", "بين", "المقصود",
        "الفرق", "معني", "مفهوم", "اهميه", "اهمية", "دور", "سبب", "اسباب",
        "انواع", "خصائص", "مميزات", "تعريف", "سؤال", "يا", "طلاب", "شباب",
        "دكتور", "استاذ", "احجي", "كول", "فد", "اللي", "مال", "بيه", "بيها",
    )

    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        return input
            .replace(DIACRITICS_REGEX, "")
            .replace(TATWEEL_REGEX, "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')
            .replace('گ', 'ك')
            .replace('چ', 'ج')
            .replace('پ', 'ب')
            .lowercase()
            .replace(NON_WORD_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun tokenizeKeywords(input: String): List<String> {
        val normalized = normalize(input)
        if (normalized.isBlank()) return emptyList()
        return normalized
            .split(' ')
            .filter { it.length >= 2 }
            .flatMap { token ->
                val list = mutableListOf(token)
                // Strip common Arabic definite article & prefixes for stronger matching
                val stripped = stripArabicPrefixes(token)
                if (stripped.length >= 3 && stripped != token) {
                    list.add(stripped)
                }
                list
            }
            .filterNot { it in STOP_WORDS }
            .distinct()
    }

    fun stripArabicPrefixes(word: String): String {
        var w = word
        if (w.length > 4 && (w.startsWith("وال") || w.startsWith("بال") || w.startsWith("كال") || w.startsWith("فال"))) {
            w = w.substring(3)
        } else if (w.length > 3 && w.startsWith("ال")) {
            w = w.substring(2)
        } else if (w.length > 3 && w.startsWith("لل")) {
            w = w.substring(2)
        }
        return w
    }

    fun jaccardSimilarity(a: String, b: String): Double {
        val setA = tokenizeKeywords(a).toSet().ifEmpty { normalize(a).split(' ').filter { it.isNotBlank() }.toSet() }
        val setB = tokenizeKeywords(b).toSet().ifEmpty { normalize(b).split(' ').filter { it.isNotBlank() }.toSet() }
        if (setA.isEmpty() || setB.isEmpty()) return 0.0
        val intersection = setA.intersect(setB).size.toDouble()
        val union = setA.union(setB).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }
}
