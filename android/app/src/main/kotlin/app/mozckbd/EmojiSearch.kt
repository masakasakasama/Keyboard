package app.mozckbd

import android.content.Context
import android.graphics.Paint
import java.text.Normalizer
import java.util.Locale

/** 絵文字の名前と検索語を、日本語・英語・ドイツ語まとめて引く。 */
object EmojiSearch {
    private const val RESULT_LIMIT = 80
    private val spaces = Regex("[\\s\\p{Z}\\p{Pd}]+")
    private val latinMarks = Regex("(?<=[a-z])\\p{M}+")

    private val readings = mapOf(
        "❤️" to "あかいはーと",
        "💙" to "あおいはーと",
        "😊" to "えがお|にこにこ|わらう",
        "😂" to "なきわらい|うれしなみだ",
        "😭" to "おおなき|ごうきゅう",
        "😢" to "なみだ|かなしい",
        "👍" to "いいね|おやゆび",
        "🙏" to "ありがとう|おねがい|かんしゃ",
        "✌️" to "ぴーす|しょうり",
        "🎉" to "おめでとう|いわい",
        "🎂" to "たんじょうび",
        "☀️" to "たいよう|はれ",
        "🌙" to "つき|みかづき",
        "🐶" to "いぬ",
        "🐱" to "ねこ",
        "🚗" to "くるま|じどうしゃ",
        "✈️" to "ひこうき",
        "🍣" to "すし|おすし",
        "☕" to "こーひー",
        "🍺" to "びーる",
        "🔥" to "ひ|ほのお",
        "💩" to "うんち",
        "💪" to "ちから|きんにく"
    )

    @Volatile private var index: Index? = null

    fun prepare(context: Context) { getIndex(context) }

    fun find(context: Context, query: String): List<String> {
        if (query.isBlank() || query.length > 128) return emptyList()
        val search = getIndex(context)
        val paint = Paint()
        return search.find(query, paint::hasGlyph)
    }

    private fun getIndex(context: Context): Index = index ?: synchronized(this) {
        index ?: context.assets.open("emoji_search.tsv").bufferedReader().use {
            Index(it.lineSequence())
        }.also { index = it }
    }

    private fun kanaAndCase(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return buildString {
            for (c in normalized) {
                append(if (c in 'ァ'..'ヶ' || c in 'ヽ'..'ヾ') c - 0x60 else c)
            }
        }.replace("ß", "ss").replace(spaces, " ").trim()
    }

    private fun withoutLatinMarks(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return Normalizer.normalize(decomposed.replace(latinMarks, ""), Normalizer.Form.NFC)
    }

    private fun keywordForms(value: String): List<String> {
        val normalized = kanaAndCase(value)
        val germanSpelling = normalized.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
        return listOf(withoutLatinMarks(normalized), withoutLatinMarks(germanSpelling))
    }

    internal class Index(lines: Sequence<String>) {
        private class Entry(val emoji: String, val phrases: Set<String>) {
            private val words = phrases.flatMap { it.split(' ') }.toSet()

            fun rank(query: String, terms: List<String>): Int {
                if (query in phrases) return 0
                var rank = 1
                for (term in terms) {
                    val termRank = when {
                        term in words -> 1
                        words.any { it.startsWith(term) } -> 2
                        words.any { it.contains(term) } -> 3
                        else -> return 4
                    }
                    rank = maxOf(rank, termRank)
                }
                return rank
            }
        }

        private val entries = buildMap<String, MutableSet<String>> {
            for (line in lines) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val emoji = line.substring(0, tab)
                val phrases = getOrPut(emoji) { mutableSetOf() }
                phrases.add(emoji)
                val aliases = line.substring(tab + 1).split('|') + readings[emoji].orEmpty().split('|')
                for (alias in aliases) phrases.addAll(keywordForms(alias).filter { it.isNotEmpty() })
            }
        }.map { (emoji, phrases) -> Entry(emoji, phrases) }

        fun find(query: String, hasGlyph: (String) -> Boolean): List<String> {
            val normalized = withoutLatinMarks(kanaAndCase(query))
            if (normalized.isEmpty()) return emptyList()
            val terms = normalized.split(' ')
            val ranks = List(4) { mutableListOf<String>() }
            for (entry in entries) {
                val rank = entry.rank(normalized, terms)
                if (rank < ranks.size) ranks[rank].add(entry.emoji)
            }
            return ranks.asSequence().flatten().filter(hasGlyph).take(RESULT_LIMIT).toList()
        }
    }
}
