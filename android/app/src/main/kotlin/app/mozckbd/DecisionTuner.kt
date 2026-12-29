package app.mozckbd

/**
 * 補正の結果だけを数える。入力文字・座標・入力先は保存しない。
 * 少数の失敗で設定が変わらないよう、24件単位で1段ずつ調整。
 * 弱い補正でも試せる範囲を残し、十分な成功が続けば従来の強さに戻す。
 * これは観測された訂正の参考値であり、真の誤入力率ではない。
 */
class DecisionTuner(saved: String = "") {
    var level = 2; private set
    var observed = 0; private set
    var rejected = 0; private set
    var changes = 0; private set
    init {
        val v = saved.split(',').map { it.toIntOrNull() }
        val l = v.getOrNull(0); val n = v.getOrNull(1); val r = v.getOrNull(2); val c = v.getOrNull(3)
        if (l != null && l in 0..2 && n != null && n in 0 until WINDOW &&
            r != null && r in 0..n && c != null && c >= 0) {
            level = l; observed = n; rejected = r; changes = c
        }
    }

    fun observe(accepted: Boolean) {
        observed++
        if (!accepted) rejected++
        if (observed < WINDOW) return
        val old = level
        level = when {
            rejected >= 5 -> (level - 1).coerceAtLeast(0)
            rejected <= 1 -> (level + 1).coerceAtMost(2)
            else -> level
        }
        if (old != level && changes < Int.MAX_VALUE) changes++
        observed = 0; rejected = 0
    }

    val flickLimit get() = floatArrayOf(6f, 9f, 12f)[level]
    val contextMargin get() = doubleArrayOf(3.0, 1.5, 0.0)[level]
    val label get() = listOf("慎重", "控えめ", "標準")[level]
    fun save() = "$level,$observed,$rejected,$changes"
    companion object { const val WINDOW = 24 }
}
