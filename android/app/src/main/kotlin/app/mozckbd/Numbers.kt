package app.mozckbd

import kotlin.math.hypot

/** 数字の後に続く言葉。数字そのものには手を加えない */
object Numbers {
    /** カーソルの直前の数字（2・10:30・1,500）。英字や記号に続くもの（mp3・v1.2）は対象にしない */
    fun before(b: String) = AT_END.find(b)?.value ?: ""
    private val AT_END = Regex("(?<![\\p{L}\\p{N}_.,:/@#&=-])\\d+(?:[.,:]\\d+)*$")

    // ---- 英語・ドイツ語 ----
    /** 2 → nd。小数や時刻、1,500 には付けない */
    private fun ordinal(n: String): String? {
        if (n.length > 4 || n.any { !it.isDigit() } || n[0] == '0') return null
        return if (n.takeLast(2) in listOf("11", "12", "13")) "th" else when (n.last()) { '1' -> "st"; '2' -> "nd"; '3' -> "rd"; else -> "th" }
    }
    private fun clock(n: String) = if (':' in n) n.substringBefore(':').toIntOrNull() in 1..12 && n.count { it == ':' } == 1 else n.length <= 2 && n.toInt() in 1..12
    // そのままで正しい続き。書き方が決まっているものは、その形
    private val UNITS = ("am pm min km kg cm mm ml mg GB MB TB KB Hz kHz MHz GHz px pt hr hrs mins sec secs ms ft in lb lbs oz mi yd fps mph kW kWh mAh bpm dpi pcs ppl wk wks yr yrs yo kcal " +
        "K D G FA P x m g k s h d l w v").split(' ')
    private val WORDS = "minute hour day week month year second time percent dollar euro night person point item page mile meter step question star guest ticket kid friend room kilometer pound degree cup".split(' ')
    private val WORDS_DE = "Uhr Tage Wochen Monate Jahre Stunden Minuten Sekunden Euro Prozent Personen Leute Mal Stück Kilometer Meter Grad Seiten Nächte Kinder Zimmer".split(' ')
    private val ONE_DE = "Uhr Tag Woche Monat Jahr Stunde Minute Sekunde Euro Prozent Person Mal Stück Kilometer Meter Grad Seite Nacht Kind Zimmer".split(' ')
    // 空白を忘れただけかもしれない短い語（1at → 1 at）。1st などには直さない
    private val SHORT = "at as is it in on or of to an be by do go he hi if me my no so up us we ab am da du er es im ja um zu so".split(' ').toSet()
    private fun words(n: String) = if (English.german) (if (n == "1") ONE_DE else WORDS_DE) else WORDS.map { if (n == "1" || it == "percent") it else if (it == "person") "people" else it + "s" }

    private fun near(a: Char, b: Char): Boolean { if (a == b) return true; val p = English.centers("$a$b"); return hypot(p[0].first - p[1].first, p[0].second - p[1].second) < 1.3f }
    /** 隣のキーを1つ打ち間違えたか、2字の順が逆 */
    private fun slip(t: String, w: String) = t.length == w.length && (t.indices.count { t[it] != w[it] } == 1 && t.indices.all { near(t[it], w[it]) } || t.length == 2 && t[0] == w[1] && t[1] == w[0])

    class Guess(val cands: List<String>, val auto: String)
    /** 数字 n の後に英字 tail を打ったとき。候補は数字も含めた形。more は、続きを普通の語とみたときの候補 */
    fun english(n: String, tail: String, more: List<String>): Guess {
        val t = tail.lowercase(); val o = if (English.german) null else ordinal(n); val time = clock(n) && !English.german
        val exact = UNITS.firstOrNull { it.lowercase() == t }?.takeIf { t !in setOf("am", "pm") || time }
        // 2md → 2nd、2th → 2nd、7pn → 7pm。それ以外は候補に出すだけ
        val auto = if (English.german || t.length != 2 || exact != null || t in SHORT || t == o) null
            else o?.takeIf { slip(t, it) || t in listOf("st", "nd", "rd", "th") } ?: if (time) listOf("pm", "am").firstOrNull { slip(t, it) } else null
        val half = if (time) listOf("pm", "am") else emptyList()
        val units = (half + UNITS.filter { it !in setOf("am", "pm") }).filter { it.length > 1 }
        val full = words(n).filter { it.lowercase().startsWith(t) }.take(3).map { " $it" }
        val l = listOfNotNull(auto) + listOfNotNull(o?.takeIf { it.startsWith(t) }) + listOfNotNull(exact) + full.take(if (t.length > 1) 3 else 1) + listOfNotNull(o?.takeIf { t.length == 1 && near(t[0], it[0]) }) + units.filter { it.lowercase().startsWith(t) }.take(3) + full +
            (if (t.length == 2) units.filter { slip(t, it.lowercase()) }.take(2) else emptyList()) + (if (t.length > 1) more.map { " $it" }.filter { m -> full.none { it != m && (it == m + "s" || m == it + "s") } } else emptyList())
        return Guess((listOf(tail) + l).distinct().map { n + it }, auto?.let { n + it } ?: "")
    }
    /** 1〜2けたの数字か時刻を打った直後。長い番号や年には何も出さない */
    fun english(n: String): List<String> {
        if (n.isEmpty() || ':' !in n && (n.length > 2 || n[0] == '0')) return emptyList()
        val half = if (clock(n) && !English.german) listOf("pm", "am") else emptyList()
        return (if (':' in n) half else listOfNotNull(if (English.german) null else ordinal(n)) + half + (if (English.german) listOf(" Uhr") else emptyList()) + words(n).filter { it != "Uhr" }.take(3).map { " $it" } + "%").map { n + it }
    }

    // ---- 日本語 ----
    // 数字の後では、ふつうの変換で前に来ない数え方
    private val COUNT = mapOf("ごう" to "号", "じょう" to "畳", "がっき" to "学期", "さい" to "歳", "じすぎ" to "時過ぎ")
    /** 数字の後の読みに合う数え方。無ければ null */
    fun counter(b: String, yomi: String): String? {
        val n = AT_END.find(b.map { if (it in '０'..'９') it - 0xFEE0 else it }.joinToString(""))?.value ?: return null
        COUNT[yomi]?.let { return it }
        if (n.length == 1 && n != "0") when (yomi) { "つ" -> return "つ"; "つめ" -> return "つ目" }
        return if (yomi == "か" && n.toIntOrNull() in setOf(2, 3, 4, 5, 6, 7, 8, 9, 10, 14, 20, 24)) "日" else null
    }
    /** 数字の直後に出す続き。前の文字から、時刻か日付かを見分ける */
    fun japanese(b: String): List<String> {
        val h = b.map { if (it in '０'..'９') it - 0xFEE0 else it }.joinToString(""); val n = h.takeLastWhile { it.isDigit() }; val left = h.dropLast(n.length)
        return when {
            left.endsWith(':') -> listOf("に", "から", "まで", "〜", "。", "、")
            left.endsWith('時') -> listOf("分", "分に", "分から", "分まで")
            left.endsWith("午前") || left.endsWith("午後") -> listOf("時", "時に", "時から", "時半", "時まで")
            left.endsWith('月') -> listOf("日", "日に", "日の", "日から", "日まで")
            left.endsWith('年') -> listOf("月", "ヶ月")
            left.endsWith('第') -> listOf("回", "章", "位", "号")
            n.length == 4 && n[0] in '1'..'2' -> listOf("年", "円", "人", "年の", "年に")
            n.length > 5 -> emptyList()   // 番号
            n.length > 2 -> listOf("円", "人", "個", "回", "％", "万円")
            else -> listOf("時", "日", "人", "月", "分", "回", "個", "年", "歳", "時間", "％", "円")
        }
    }
}
