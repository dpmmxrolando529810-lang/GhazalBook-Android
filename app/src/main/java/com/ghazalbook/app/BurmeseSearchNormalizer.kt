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

    /**
     * Lightweight, zero-dependency Zawgyi -> Myanmar Unicode auto-converter for Search queries.
     * Single-pass mapping prevents double-replacement bugs.
     */
    fun isLikelyZawgyi(input: String): Boolean {
        for (i in input.indices) {
            val c = input[i].code
            // Strictly Zawgyi-only codepoints in Burmese (NEVER 0x103D medial wa!)
            if (c == 0x1033 || c == 0x1034 || c in 0x1060..0x1097) return true
            val prev = if (i > 0) input[i - 1].code else 0
            val prevIsConsOrMedial = (prev in 0x1000..0x102A) || (prev in 0x103B..0x103E)
            // Visual pre-consonant ေ (U+1031) only when NOT after a consonant/medial
            if (c == 0x1031 && !prevIsConsOrMedial && i + 1 < input.length && input[i + 1].code in 0x1000..0x102A) return true
            // Visual pre-consonant medial ra ြ (Zawgyi U+103B) only when NOT after a consonant
            if (c == 0x103B && prev !in 0x1000..0x1021 && i + 1 < input.length && input[i + 1].code in 0x1000..0x1021) return true
        }
        return false
    }

    fun zawgyiToUnicode(input: String): String {
        if (!isLikelyZawgyi(input)) return input
        val sb = StringBuilder(input.length + 8)
        for (ch in input) {
            when (ch.code) {
                0x1033 -> sb.append('\u102F')
                0x1034 -> sb.append('\u1030')
                0x1039 -> sb.append('\u103A')
                0x103A -> sb.append('\u103B')
                0x103B, 0x107E, 0x107F, 0x1080, 0x1081, 0x1082, 0x1083, 0x1084 -> sb.append('\u103C')
                0x103C -> sb.append('\u103D')
                0x103D, 0x1087 -> sb.append('\u103E')
                0x106A -> sb.append('\u1009')
                0x106B -> sb.append('\u100A')
                0x1088 -> { sb.append('\u103E'); sb.append('\u102F') }
                0x1089 -> { sb.append('\u103E'); sb.append('\u1030') }
                0x108A -> { sb.append('\u103D'); sb.append('\u103E') }
                0x108E -> { sb.append('\u102D'); sb.append('\u1036') }
                0x108F -> sb.append('\u1014')
                0x1090 -> sb.append('\u101B')
                0x1094, 0x1095 -> sb.append('\u1037')
                else -> sb.append(ch)
            }
        }
        var s = sb.toString()
        // Reorder visual pre-consonant ေ (U+1031) and medial ra ြ (U+103C) after base consonant
        s = Regex("(\u103C)([\u1000-\u1021])").replace(s, "$2$1")
        s = Regex("(\u1031)([\u1000-\u1021])([\u103B-\u103E]*)").replace(s, "$2$3$1")
        return s
    }

    fun normalize(input: String): String {
        val cleaned = zawgyiToUnicode(input)
        val pureNum = isPureNumber(cleaned)
        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned.lowercase()) {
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

        // 3. Full-text body search (searches inside poem text when OCR body is indexed)
        if (item.normalizedBody.isNotEmpty()) {
            if (item.normalizedBody.contains(q)) return 40
            if (tokens.size > 1 && tokens.all { item.normalizedBody.contains(it) }) return 36
        }

        // 4. Consonant-skeleton fuzzy fallback (typo/vowel & OCR tolerant)
        val qSkel = consonantSkeleton(trimmed)
        if (qSkel.length >= 2) {
            val titleSkel = consonantSkeleton(item.title)
            if (titleSkel.startsWith(qSkel)) return 34
            if (titleSkel.contains(qSkel)) return 30
            if (qSkel.length >= 3 && item.body.isNotEmpty()) {
                val bodySkel = consonantSkeleton(item.body)
                if (bodySkel.contains(qSkel)) return 26
            }
        }

        return 0
    }

    /**
     * Extracts a clean ~65-char matched snippet from OCR body when searching inside poem text.
     */
    fun extractBodySnippet(body: String, rawQuery: String): String? {
        if (body.isEmpty() || rawQuery.isBlank()) return null
        val cleaned = zawgyiToUnicode(rawQuery.trim())
        val firstToken = cleaned.split(Regex("\\s+")).firstOrNull { it.isNotEmpty() } ?: return null
        val qNorm = normalize(firstToken)
        if (qNorm.length < 2) return null
        // Direct search first (with ၀->ဝ fix)
        val probe = firstToken.replace('၀', 'ဝ')
        var idx = body.indexOf(probe, ignoreCase = true)
        if (idx < 0 && probe.length >= 3) {
            idx = body.indexOf(probe.take(3), ignoreCase = true)
        }
        if (idx < 0) return null
        val start = (idx - 18).coerceAtLeast(0)
        val end = (idx + probe.length + 34).coerceAtMost(body.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < body.length) "…" else ""
        return prefix + body.substring(start, end).trim() + suffix
    }
}
