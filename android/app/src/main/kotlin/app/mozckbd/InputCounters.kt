package app.mozckbd

import java.util.Locale

/** 文字・座標・入力先・時刻は記録しない。件数のみ。削除は誤字とは限らない。 */
data class InputCounters(
    val keys: Long = 0, val deletes: Long = 0, val candidates: Long = 0, val adjusted: Long = 0,
    val flicks: Long = 0, val flickRejected: Long = 0, val words: Long = 0, val fixes: Long = 0,
    val contextFixes: Long = 0, val undoFixes: Long = 0, val contextUndo: Long = 0
) {
    fun values() = longArrayOf(keys, deletes, candidates, adjusted, flicks, flickRejected, words, fixes, contextFixes, undoFixes, contextUndo)
    operator fun plus(other: InputCounters): InputCounters {
        val a = values(); val b = other.values()
        return from { i -> a[i] + b[i] }
    }
    fun summary(): String {
        val rate = if (keys == 0L) "未計測" else String.format(Locale.JAPAN, "%.1f回", 100.0 * deletes / keys)
        return "文字キー：${keys}回　削除キー：${deletes}回\n100文字キーあたりの削除：$rate\n" +
            "候補の選択：${candidates}回　フリック：${flicks}回\n方向補正：${adjusted}回（確定前の削除 ${flickRejected}回）\n" +
            "英単語確定：${words}回　自動修正：${fixes}回\n文脈による再修正：${contextFixes}回　自動修正の取消：${undoFixes}回（文脈 ${contextUndo}回）"
    }
    companion object {
        val fields = listOf("keys", "deletes", "candidates", "adjusted", "flicks", "flickRejected", "words", "fixes", "contextFixes", "undoFixes", "contextUndo")
        fun from(v: (Int) -> Long) = InputCounters(v(0), v(1), v(2), v(3), v(4), v(5), v(6), v(7), v(8), v(9), v(10))
    }
}

/** 指定文と入力結果をその場で比較。保存するのは文字数・誤り数・試行回数だけ。 */
data class PracticeScore(val characters: Long = 0, val errors: Long = 0, val trials: Long = 0) {
    operator fun plus(o: PracticeScore) = PracticeScore(characters + o.characters, errors + o.errors, trials + o.trials)
    fun summary() = if (characters == 0L) "未計測" else String.format(Locale.JAPAN,
        "文字誤り率 %.1f%%（%d文字・%d誤り・%d回）", 100.0 * errors / characters, characters, errors, trials)

    companion object {
        const val MAX_LENGTH = 256
        fun measure(reference: String, typed: String): PracticeScore? {
            val a = reference.codePoints().toArray(); val b = typed.codePoints().toArray()
            if (a.isEmpty() || a.size > MAX_LENGTH || b.size > MAX_LENGTH) return null
            var previous = IntArray(b.size + 1) { it }
            for (i in a.indices) {
                val row = IntArray(b.size + 1); row[0] = i + 1
                for (j in b.indices) row[j + 1] = minOf(previous[j + 1] + 1, row[j] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
                previous = row
            }
            return PracticeScore(a.size.toLong(), previous.last().toLong(), 1)
        }
    }
}

enum class EnglishInputEvent { WORD, FIX, CONTEXT_FIX, UNDO, CONTEXT_UNDO, CONTEXT_ACCEPTED }

/** 実際に候補が表示された入力操作と、そこから選択した操作の件数。正答率ではない。 */
data class TypingQuality(val keys: Long = 0, val deletes: Long = 0, val shown: Long = 0,
                        val picked: Long = 0, val lagCount: Long = 0, val lagMs: Long = 0) {
    operator fun plus(o: TypingQuality) = TypingQuality(keys + o.keys, deletes + o.deletes,
        shown + o.shown, picked + o.picked, lagCount + o.lagCount, lagMs + o.lagMs)
    fun save() = listOf(keys, deletes, shown, picked, lagCount, lagMs).joinToString(",")
    fun summary(): String {
        val choice = if (shown == 0L) "未計測" else "%.1f%%（%d/%d）".format(100.0 * picked / shown, picked, shown)
        val del = if (keys == 0L) "未計測" else "%.1f回".format(100.0 * deletes / keys)
        val delay = if (lagCount == 0L) "未計測" else "%.1fms".format(lagMs.toDouble() / lagCount)
        return "候補選択率 $choice・100キーあたり削除 $del・平均処理 $delay"
    }
    companion object {
        fun parse(s: String): TypingQuality {
            val a = s.split(',').mapNotNull { it.toLongOrNull()?.takeIf { n -> n >= 0 } }
            return if (a.size == 6) TypingQuality(a[0], a[1], a[2], a[3], a[4], a[5]) else TypingQuality()
        }
    }
}
