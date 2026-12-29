package app.mozckbd

/** ローマ字をひらがなにする。まだ決まらない分は英字のまま残す。 */
object Romaji {
    private val map = HashMap<String, String>()

    init {
        val rows = mapOf(
            "" to "あいうえお", "k" to "かきくけこ", "s" to "さしすせそ", "t" to "たちつてと", "n" to "なにぬねの",
            "h" to "はひふへほ", "m" to "まみむめも", "r" to "らりるれろ", "g" to "がぎぐげご", "z" to "ざじずぜぞ",
            "d" to "だぢづでど", "b" to "ばびぶべぼ", "p" to "ぱぴぷぺぽ", "x" to "ぁぃぅぇぉ", "l" to "ぁぃぅぇぉ",
        )
        for ((c, k) in rows) "aiueo".forEachIndexed { i, v -> map["$c$v"] = k[i].toString() }
        ("ya や yu ゆ yo よ wa わ wo を nn ん n' ん shi し chi ち tsu つ fu ふ ji じ xtu っ ltu っ xtsu っ xya ゃ xyu ゅ xyo ょ " +
            "lya ゃ lyu ゅ lyo ょ vu ゔ fa ふぁ fi ふぃ fe ふぇ fo ふぉ thi てぃ dhi でぃ twu とぅ dwu どぅ wi うぃ we うぇ " +
            "va ゔぁ vi ゔぃ ve ゔぇ vo ゔぉ she しぇ che ちぇ je じぇ tsa つぁ tse つぇ tso つぉ").split(' ')
            .chunked(2).forEach { (r, k) -> map[r] = k }
        for ((c, h) in mapOf("ky" to 'き', "sy" to 'し', "sh" to 'し', "ty" to 'ち', "ch" to 'ち', "cy" to 'ち', "ny" to 'に', "hy" to 'ひ',
            "my" to 'み', "ry" to 'り', "gy" to 'ぎ', "j" to 'じ', "jy" to 'じ', "zy" to 'じ', "dy" to 'ぢ', "by" to 'び', "py" to 'ぴ')) {
            map["${c}a"] = "${h}ゃ"; map["${c}u"] = "${h}ゅ"; map["${c}o"] = "${h}ょ"
        }
    }

    fun convert(s: String): String {
        val o = StringBuilder(); var i = 0
        while (i < s.length) {
            val n = (4 downTo 1).firstOrNull { i + it <= s.length && s.substring(i, i + it) in map }
            val c = s[i]; val next = s.getOrNull(i + 1)
            when {
                n != null -> { o.append(map[s.substring(i, i + n)]); i += n }
                c in 'a'..'z' && c == next && c != 'n' && c !in "aiueo" -> { o.append('っ'); i++ }
                c == 'n' && next != null && next in 'a'..'z' && next !in "aiueoyn" -> { o.append('ん'); i++ }
                c == '-' -> { o.append('ー'); i++ }
                else -> { o.append(c); i++ }
            }
        }
        return o.toString()
    }

    /** 変換や確定の直前に、最後に残った n を「ん」にする */
    fun finish(s: String) = if (s.endsWith("n")) s.dropLast(1) + "ん" else s

    /** 末尾の、まだかなになっていない英字の長さ */
    fun tail(s: String) = s.length - s.trimEnd { it in 'a'..'z' }.length
}
