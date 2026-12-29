package app.mozckbd

/** 文字・座標・入力先・時刻は記録しない。件数のみ。削除は誤字とは限らない。 */
data class InputCounters(val keys: Long = 0, val deletes: Long = 0, val candidates: Long = 0, val adjusted: Long = 0) {
    operator fun plus(other: InputCounters) = InputCounters(keys + other.keys, deletes + other.deletes, candidates + other.candidates, adjusted + other.adjusted)
    fun summary(): String {
        val rate = if (keys == 0L) "未計測" else String.format(java.util.Locale.JAPAN, "%.1f回", 100.0 * deletes / keys)
        return "文字キー：${keys}回　削除キー：${deletes}回\n100文字キーあたりの削除：$rate\n候補の選択：${candidates}回　方向補正：${adjusted}回"
    }
}
