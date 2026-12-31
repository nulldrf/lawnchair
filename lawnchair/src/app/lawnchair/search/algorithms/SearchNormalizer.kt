package app.lawnchair.search.algorithms

import java.text.Normalizer
import java.util.Locale

// Strip non-spacing marks (\p{Mn}) except Japanese dakuten/handakuten (\u3099, \u309A) so
// voiced/semi-voiced kana stay distinct after NFC recomposition.
private val NON_SPACING_MARKS = "[\\p{Mn}&&[^\\u3099\\u309A]]+".toRegex()
private val FORMAT_CHARS = "\\p{Cf}+".toRegex()

private const val HANGUL_BASE = 0xAC00
private const val HANGUL_END = 0xD7A3
private const val HANGUL_CHOSEONG_STRIDE = 21 * 28
private val HANGUL_CHOSEONG_TABLE = charArrayOf(
    'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ',
    'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
)
private val HANGUL_CHOSEONG_SET = HANGUL_CHOSEONG_TABLE.toHashSet()

/**
 * Normalizes app labels and search queries for multilingual matching.
 *
 * - Fast-paths pure ASCII inputs.
 * - Uses `NFKD` -> strip non-spacing marks (`\p{Mn}`, preserving Japanese dakuten/handakuten)
 *   and invisible format chars (`\p{Cf}`) -> `NFC` recomposition (keeping Hangul syllables and
 *   spacing marks intact).
 * - Folds non-decomposing European Latin letters and ligatures (`ł`, `ø`, `đ`, `þ`, `ß`, `æ`,
 *   `œ`, `ı`, etc.).
 * - Folds Arabic/Persian letter variants (`ٱ -> ا`, `ى/ی -> ي`, `ة -> ه`, `ک -> ك`), removes
 *   tatweel (`ـ`), and maps Arabic-Indic / Extended Arabic-Indic digits to ASCII `0-9`.
 * - Folds Japanese Katakana (`ァ-ヶ`) to Hiragana (`ぁ-ゖ`) so Hiragana and Katakana queries
 *   match interchangeably.
 *
 * Both sides of a comparison must be normalized with the same [lowercase] value (or pass
 * `lowercase = false` for titles when matching with camel-case-aware
 * [com.android.launcher3.search.StringMatcherUtility]).
 */
fun normalizeForSearch(input: String, lowercase: Boolean = true): String {
    if (input.isEmpty()) return input

    // Fast path: plain ASCII never contains diacritics, format chars, or non-ASCII scripts.
    if (input.all { it.code < 0x80 }) {
        return if (lowercase) input.lowercase(Locale.ROOT) else input
    }

    val text = if (lowercase) input.lowercase(Locale.ROOT) else input
    val stripped = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(NON_SPACING_MARKS, "")
        .replace(FORMAT_CHARS, "")
    val composed = Normalizer.normalize(stripped, Normalizer.Form.NFC)

    return buildString(composed.length) {
        for (c in composed) {
            when (c) {
                // Non-decomposing European Latin letters and ligatures
                'Ł' -> append('L')

                'ł' -> append('l')

                'Ø' -> append('O')

                'ø' -> append('o')

                'Đ', 'Ð' -> append('D')

                'đ', 'ð' -> append('d')

                'Þ' -> append("Th")

                'þ' -> append("th")

                'Ħ' -> append('H')

                'ħ' -> append('h')

                'Ŧ' -> append('T')

                'ŧ' -> append('t')

                'Ŋ' -> append('N')

                'ŋ' -> append('n')

                'ı' -> append('i')

                'ẞ' -> append("SS")

                'ß' -> append("ss")

                'Æ' -> append("Ae")

                'æ' -> append("ae")

                'Œ' -> append("Oe")

                'œ' -> append("oe")

                // Arabic & Persian letter variants
                // Alef wasla -> alef
                '\u0671' -> append('\u0627')

                // Alef maksura / Farsi yeh -> yeh
                '\u0649', '\u06CC' -> append('\u064A')

                // Teh marbuta -> heh
                '\u0629' -> append('\u0647')

                // Keheh -> kaf
                '\u06A9' -> append('\u0643')

                // Tatweel
                '\u0640' -> {}

                // Arabic-Indic digits
                in '\u0660'..'\u0669' -> append('0' + (c - '\u0660'))

                // Extended Arabic-Indic (Persian/Urdu) digits
                in '\u06F0'..'\u06F9' -> append('0' + (c - '\u06F0'))

                // Japanese Katakana (ァ-ヶ) -> Hiragana (ぁ-ゖ)
                in '\u30A1'..'\u30F6' -> append((c.code - 0x60).toChar())

                else -> append(c)
            }
        }
    }
}

/**
 * Returns whether this string contains a character from the Arabic script.
 */
fun String.containsArabicScript(): Boolean = any {
    Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC
}

/**
 * Returns whether this string contains at least one precomposed Hangul syllable.
 */
fun String.containsHangulSyllable(): Boolean = any { it.code in HANGUL_BASE..HANGUL_END }

/**
 * Returns whether [this] is a non-empty Korean Choseong (initial consonant) query
 * (e.g. `ㅋㅌ` for `카카오톡`, `ㅅㅈ` for `설정`).
 */
fun String.isHangulChoseongQuery(): Boolean {
    var hasChoseong = false
    for (c in this) {
        when {
            c in HANGUL_CHOSEONG_SET -> hasChoseong = true
            c.isWhitespace() -> {}
            else -> return false
        }
    }
    return hasChoseong
}

/**
 * Extracts the Hangul initial consonants (Choseong) from [input], keeping spaces and
 * non-Hangul characters as-is so word boundaries are preserved.
 */
fun extractHangulChoseong(input: String): String = buildString(input.length) {
    for (c in input) {
        val code = c.code
        if (code in HANGUL_BASE..HANGUL_END) {
            append(HANGUL_CHOSEONG_TABLE[(code - HANGUL_BASE) / HANGUL_CHOSEONG_STRIDE])
        } else {
            append(c)
        }
    }
}
