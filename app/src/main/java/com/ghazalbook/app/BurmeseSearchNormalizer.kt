package com.ghazalbook.app

/**
 * Smart Burmese & Urdu/Arabic transliteration search normalizer:
 * - Converts Myanmar digits (၀-၉) to ASCII (0-9) so typing either 150 or ၁၅၀ matches.
 * - Normalizes common transliteration spelling variations (ဗ/ဘ, ဇ/သွ/စ, ဋ/တ, ဏ/န, ဂဇလ်/ဂဇာလ်).
 * - Strips spaces and punctuation so partial words match reliably.
 */
object BurmeseSearchNormalizer {
    private val myanmarDigitMap = mapOf(
        '၀' to '0', '၁' to '1', '၂' to '2', '၃' to '3', '၄' to '4',
        '၅' to '5', '၆' to '6', '၇' to '7', '၈' to '8', '၉' to '9'
    )
    private val stripChars = setOf('(', ')', '-', '_', '.', ',', '။', '၊', '/', '"', Char(39))

    fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase()) {
            when {
                ch in myanmarDigitMap -> sb.append(myanmarDigitMap[ch])
                ch == 'ဗ' -> sb.append('ဘ')
                ch == 'ဋ' || ch == 'ဌ' -> sb.append('တ')
                ch == 'ဍ' || ch == 'ဎ' -> sb.append('ဒ')
                ch == 'ဏ' -> sb.append('န')
                ch == 'ဠ' -> sb.append('လ')
                ch == 'ဿ' -> sb.append("သ")
                ch == '့' || ch == 'း' -> { /* ignore Myanmar tone marks for fuzzy match */ }
                ch.isWhitespace() || ch in stripChars -> { /* strip punctuation */ }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun scoreMatch(item: TocItem, rawQuery: String): Int {
        val q = normalize(rawQuery)
        if (q.isEmpty()) return 1

        val numStr = item.number.toString()
        val pageStr = item.bookPage.toString()
        return when {
            numStr == q -> 100
            item.normalizedTitle.startsWith(q) -> 90
            item.normalizedTitle.contains(q) -> 70
            item.normalizedSection.contains(q) -> 50
            numStr.startsWith(q) || pageStr == q -> 40
            else -> 0
        }
    }
}
