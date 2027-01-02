package app.lawnchair.allapps

import android.content.Context
import androidx.annotation.StringRes
import app.lawnchair.search.algorithms.engine.provider.apps.PinyinDict
import com.android.launcher3.R
import com.android.launcher3.model.data.AppInfo
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

enum class AppDrawerSortMode(
    val value: String,
    @StringRes val labelResourceId: Int,
) {
    AZ(
        value = "az",
        labelResourceId = R.string.app_drawer_sort_az,
    ),
    ZA(
        value = "za",
        labelResourceId = R.string.app_drawer_sort_za,
    ),
    ;

    companion object {
        fun fromString(value: String?): AppDrawerSortMode = entries.firstOrNull { it.value == value } ?: AZ
    }
}

/**
 * Builds multilingual sort keys so CJK (Mandarin Pinyin), Japanese (Hiragana/Katakana),
 * Korean (Hangul), and accented/extended Latin app labels interleave naturally with ASCII A-Z
 * instead of being grouped at the bottom of the app drawer.
 */
object AppDrawerSortHelper {

    private val NON_SPACING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")

    // Initial consonants (Choseong) for Hangul syllable decomposition (U+AC00..U+D7A3).
    private val HANGUL_INITIAL = arrayOf(
        "g", "gg", "n", "d", "dd", "r", "m", "b", "bb",
        "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h",
    )

    // Medial vowels (Jungseong) for Hangul syllable decomposition.
    private val HANGUL_MEDIAL = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae",
        "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i",
    )

    // Hiragana → Hepburn Romaji table (Katakana is shifted to Hiragana before lookup).
    private val HIRAGANA_ROMAJI = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'っ' to "",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'ゐ' to "i", 'ゑ' to "e", 'を' to "o", 'ん' to "n",
        'ゔ' to "vu", 'ゎ' to "wa",
        'ー' to "",
    )

    private fun foldLatinChar(ch: Char): String? = when (ch) {
        'ß', 'ẞ' -> "ss"
        'æ', 'Æ' -> "ae"
        'œ', 'Œ' -> "oe"
        'ø', 'Ø' -> "o"
        'ł', 'Ł' -> "l"
        'đ', 'Đ', 'ð', 'Ð' -> "d"
        'þ', 'Þ' -> "th"
        'ħ', 'Ħ' -> "h"
        'ı' -> "i"
        'ĳ', 'Ĳ' -> "ij"
        'ŋ', 'Ŋ' -> "n"
        'ŧ', 'Ŧ' -> "t"
        else -> null
    }

    /**
     * Converts [label] into a lowercase, collation-friendly key with CJK, Kana, Hangul,
     * and extended Latin transliterated to ASCII equivalents.
     */
    fun toSortKey(label: CharSequence?): String {
        if (label.isNullOrEmpty()) return ""
        val sb = StringBuilder(label.length * 2)
        for (i in label.indices) {
            val ch = label[i]
            val code = ch.code
            when {
                // Fast path for ASCII
                code in 0x20..0x7E -> sb.append(ch.lowercaseChar())

                // CJK Unified Ideographs -> primary Mandarin Pinyin reading
                PinyinDict.isCjk(ch) -> {
                    val reading = PinyinDict.getPinyins(ch)?.firstOrNull()
                    if (reading != null) sb.append(reading) else sb.append(ch)
                }

                // Katakana (U+30A1..U+30F6) -> Hiragana -> Romaji
                code in 0x30A1..0x30F6 -> {
                    val hira = (code - 0x60).toChar()
                    val romaji = HIRAGANA_ROMAJI[hira]
                    if (romaji != null) sb.append(romaji) else sb.append(ch)
                }

                // Hiragana (U+3041..U+3096) & prolonged sound mark
                code in 0x3041..0x3096 || ch == 'ー' || ch == 'ゔ' -> {
                    val romaji = HIRAGANA_ROMAJI[ch]
                    if (romaji != null) sb.append(romaji) else sb.append(ch)
                }

                // Korean Hangul syllables (U+AC00..U+D7A3) -> initial + medial romanization
                code in 0xAC00..0xD7A3 -> {
                    val syllableIndex = code - 0xAC00
                    val initialIndex = syllableIndex / (21 * 28)
                    val medialIndex = (syllableIndex % (21 * 28)) / 28
                    sb.append(HANGUL_INITIAL[initialIndex])
                    sb.append(HANGUL_MEDIAL[medialIndex])
                }

                else -> {
                    val folded = foldLatinChar(ch)
                    if (folded != null) {
                        sb.append(folded)
                    } else {
                        val normalized = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                        val stripped = NON_SPACING_MARKS.replace(normalized, "")
                        sb.append(stripped.lowercase(Locale.ROOT))
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    /**
     * Returns an uppercase A-Z section letter for labels whose transliterated sort key begins
     * with an ASCII letter so fast-scroll letters match interleaved multilingual ordering.
     */
    fun getSectionName(title: CharSequence?, fallbackSection: String?): String {
        val key = toSortKey(title)
        if (key.isNotEmpty()) {
            val first = key[0]
            if (first in 'a'..'z') {
                return first.uppercaseChar().toString()
            }
        }
        return fallbackSection.orEmpty()
    }

    fun comparator(context: Context, mode: AppDrawerSortMode): Comparator<AppInfo> {
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        val collator = Collator.getInstance(locale).apply {
            strength = Collator.SECONDARY
        }
        val base = Comparator<AppInfo> { a, b ->
            val keyA = toSortKey(a.title)
            val keyB = toSortKey(b.title)
            var result = collator.compare(keyA, keyB)
            if (result == 0) {
                result = collator.compare(a.title?.toString().orEmpty(), b.title?.toString().orEmpty())
            }
            if (result == 0) {
                val compA = a.componentName
                val compB = b.componentName
                result = when {
                    compA == null && compB == null -> 0
                    compA == null -> -1
                    compB == null -> 1
                    else -> compA.compareTo(compB)
                }
            }
            result
        }
        return if (mode == AppDrawerSortMode.ZA) base.reversed() else base
    }
}
