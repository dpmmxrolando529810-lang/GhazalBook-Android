package com.ghazalbook.app

/**
 * 2026 Smart Myanmar & Urdu/Arabic Transliteration Search Engine:
 * 1. Context-aware ၀ (Zero U+1040) <-> ဝ (Letter Wa U+101D) auto-fix:
 *    - Pure numbers (150, ၁၅၀) convert ၀-၉ -> 0-9 for exact number lookup.
 *    - Mixed/Burmese text (၀စီလာ, ဗာရ၀င်) converts ၀ -> ဝ so zero-typed words always match!
 * 2. Phonetic/transliteration normalization (ဗ/ဘ, ဋ/ဌ/တ, ဍ/ဎ/ဒ, ဏ/န, ဠ/လ, tone marks).
 * 3. Multi-word keyword matching + Consonant-Skeleton typo-tolerant fallback.
 * 4. Authentic Myanmar book TOC alphabetical grouping (က -> အ).
 */
object BurmeseSearchNormalizer {
    private val myanmarDigitMap = mapOf(
        '၀' to '0', '၁' to '1', '၂' to '2', '၃' to '3', '၄' to '4',
        '၅' to '5', '၆' to '6', '၇' to '7', '၈' to '8', '၉' to '9'
    )
    private val stripChars = setOf('(', ')', '-', '_', '.', ',', '။', '၊', '/', '"', Char(39))

    val alphabetOrder = listOf(
        "က", "ခ", "ဂ", "စ", "ဆ", "ဇ", "တ", "ဒ", "န",
        "ပ", "ဖ", "ဗ/ဘ", "မ", "ယ", "ရ/ရှ", "လ", "ဝ", "ဟ", "အ", "အခြား"
    )

    val specialSections = setOf("ဒိုအာ", "နောက်ဆက်တွဲ", "လက်ရေးမူ")

    private fun isPureNumber(input: String): Boolean {
        var hasDigit = false
        for (ch in input) {
            if (ch.isWhitespace() || ch in stripChars) continue
            if (ch in '0'..'9' || ch in myanmarDigitMap) {
                hasDigit = true
            } else {
                return false
            }
        }
        return hasDigit
    }

    fun normalize(input: String): String {
        val pureNum = isPureNumber(input)
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase()) {
            when {
                ch.isWhitespace() || ch in stripChars -> { /* strip */ }
                pureNum && ch in myanmarDigitMap -> sb.append(myanmarDigitMap[ch])
                !pureNum && ch == '၀' -> sb.append('ဝ')
                !pureNum && ch in myanmarDigitMap -> sb.append(myanmarDigitMap[ch])
                ch == 'ဗ' -> sb.append('ဘ')
                ch == 'ဋ' || ch == 'ဌ' -> sb.append('တ')
                ch == 'ဍ' || ch == 'ဎ' -> sb.append('ဒ')
                ch == 'ဏ' -> sb.append('န')
                ch == 'ဠ' -> sb.append('လ')
                ch == 'ဿ' -> sb.append('သ')
                ch == '\u1037' || ch == '\u1038' -> { /* ignore tone marks */ }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Extracts base consonants & digits for typo-tolerant fallback matching
     * (e.g. "ဝစိလ" still matches "ဝစီလာ", "မဟမဒ" matches "မိုဟမ္မဒ်").
     */
    fun consonantSkeleton(input: String): String {
        val norm = normalize(input)
        val sb = StringBuilder(norm.length)
        for (ch in norm) {
            if ((ch in '\u1000'..'\u1021') || (ch in 'a'..'z') || (ch in '0'..'9')) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Maps any Ghazal title's starting character into the exact Myanmar book TOC group.
     */
    fun letterGroup(title: String): String {
        val trimmed = title.trim()
        val first = trimmed.firstOrNull { !it.isWhitespace() && it !in stripChars } ?: return "အခြား"
        return when (first) {
            'က' -> "က"
            'ခ' -> "ခ"
            'ဂ', 'ဃ', 'င' -> "ဂ"
            'စ' -> "စ"
            'ဆ' -> "ဆ"
            'ဇ', 'ဈ' -> "ဇ"
            'တ', 'ထ', 'ဋ', 'ဌ' -> "တ"
            'ဒ', 'ဓ', 'ဍ', 'ဎ' -> "ဒ"
            'န', 'ဏ' -> "န"
            'ပ' -> "ပ"
            'ဖ' -> "ဖ"
            'ဗ', 'ဘ' -> "ဗ/ဘ"
            'မ' -> "မ"
            'ယ' -> "ယ"
            'ရ' -> "ရ/ရှ"
            'လ', 'ဠ' -> "လ"
            'ဝ', '၀' -> "ဝ"
            'ဟ', 'သ' -> "ဟ"
            'အ', 'ဧ', 'ဩ', 'ဥ', 'ဦ', 'ဣ', 'ဤ' -> "အ"
            else -> "အခြား"
        }
    }

    fun alphabetIndex(title: String): Int {
        val idx = alphabetOrder.indexOf(letterGroup(title))
        return if (idx >= 0) idx else alphabetOrder.size
    }

    fun scoreMatch(item: TocItem, rawQuery: String): Int {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return 1

        val q = normalize(trimmed)
        if (q.isEmpty()) return 1

        val numStr = item.number.toString()
        val pageStr = item.bookPage.toString()

        // 1. Exact & substring matches
        when {
            numStr == q -> return 100
            item.normalizedTitle.startsWith(q) -> return 90
            item.normalizedTitle.contains(q) -> return 75
            item.normalizedSection.contains(q) -> return 55
            numStr.startsWith(q) || pageStr == q -> return 45
        }

        // 2. Multi-word keyword search (e.g. "မိုဟမ္မဒ် အာမဒ်")
        val tokens = trimmed.split(Regex("\\s+"))
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
        if (tokens.size > 1) {
            val combined = item.normalizedTitle + " " + item.normalizedSection
            if (tokens.all { combined.contains(it) }) {
                return 65
            }
        }

        // 3. Consonant-skeleton fuzzy fallback (typo/vowel tolerant)
        val qSkel = consonantSkeleton(trimmed)
        if (qSkel.length >= 2) {
            val titleSkel = consonantSkeleton(item.title)
            if (titleSkel.startsWith(qSkel)) return 38
            if (titleSkel.contains(qSkel)) return 30
        }

        return 0
    }
}
