package app.mozckbd

import kotlin.math.*

/** かなフリックの方向だけを学ぶ。キーの位置・距離のしきい値・変換には触れない。 */
class FlickProfile(saved: String = "") {
    private data class Stat(var n: Float = 0f, var sum: Float = 0f)
    private data class Sample(val direction: Int, val error: Float, val adjusted: Boolean = false, val tune: Boolean = false)
    val tuner = DecisionTuner(saved.substringAfter("|", ""))
    private val stats = Array(5) { Stat() }
    // 中央タップや濁点も並べ、削除のときに直前のキーだけを取り除く。
    private val pending = ArrayDeque<Sample>()

    init {
        saved.substringBefore('|').split(';').forEachIndexed { i, row ->
            if (i !in 0..3) return@forEachIndexed
            val v = row.split(',')
            val n = v.getOrNull(0)?.toFloatOrNull() ?: return@forEachIndexed
            val sum = v.getOrNull(1)?.toFloatOrNull() ?: return@forEachIndexed
            if (n.isFinite() && sum.isFinite() && n in 0f..MEMORY && abs(sum) <= n * CONFIDENT + .01f)
                stats[i + 1] = Stat(n, sum)
        }
    }

    /** 学習前・無効時は現行の四方向判定のまま。補正が効くのは方向の境界付近だけ。 */
    fun direction(dx: Float, dy: Float, minDistance: Float, adaptive: Boolean, tune: Boolean = false): Int {
        val raw = baseline(dx, dy, minDistance)
        if (!adaptive || raw == 0) return raw
        val angle = angle(dx, dy)
        val limit = if (tune) tuner.flickLimit else MAX_SHIFT
        if (abs(wrap(angle - AXES[raw])) <= 45f - limit) return raw
        val learned = (1..4).filter { stats[it].n >= MIN_SAMPLES }
        if (learned.isEmpty()) return raw
        fun distance(d: Int): Float = abs(wrap(angle - AXES[d] - shift(d).coerceIn(-limit, limit)))
        // どちらとも言えない境界での反転を抑える（元の判定より3度以上近い場合だけ）。
        val best = (1..4).minBy { distance(it) }
        return if (distance(raw) - distance(best) > 3f) best else raw
    }

    /** 自信のある、補正されていないフリックだけを教材にする。打ち直しは学ばない。 */
    fun typed(dx: Float, dy: Float, minDistance: Float, chosen: Int, tune: Boolean = false) {
        val raw = baseline(dx, dy, minDistance)
        val error = if (raw != 0) wrap(angle(dx, dy) - AXES[raw]) else 0f
        val sample = if (raw != 0 && raw == chosen && abs(error) <= CONFIDENT) Sample(raw, error) else Sample(0, 0f, raw != chosen, tune)
        pending.addLast(sample)
        // 長い入力で未確定の情報が無限に増えないようにする。確定までは学習しない。
        if (pending.size > 256) pending.removeFirst()
    }

    fun neutral() { pending.addLast(Sample(0, 0f)); if (pending.size > 256) pending.removeFirst() }
    fun deleted(): Boolean {
        val p = pending.removeLastOrNull() ?: return false
        if (p.adjusted && p.tune) tuner.observe(false)
        return p.adjusted
    }
    fun discard() = pending.clear()
    fun confirmed() {
        while (pending.isNotEmpty()) {
            val p = pending.removeFirst()
            if (p.adjusted && p.tune) tuner.observe(true)
            if (p.direction == 0) continue
            val s = stats[p.direction]
            if (s.n >= MEMORY) { val k = (MEMORY - 1) / MEMORY; s.n *= k; s.sum *= k }
            s.n += 1f; s.sum += p.error
        }
    }

    fun save() = (1..4).joinToString(";") { "${stats[it].n},${stats[it].sum}" } + "|" + tuner.save()
    fun sampleCount() = (1..4).sumOf { stats[it].n.toInt() }
    private fun shift(d: Int): Float {
        val s = stats[d]
        return if (s.n < MIN_SAMPLES) 0f else (s.sum / (s.n + 12f)).coerceIn(-MAX_SHIFT, MAX_SHIFT)
    }

    companion object {
        const val MIN_SAMPLES = 12f
        const val MAX_SHIFT = 12f
        private const val MEMORY = 200f
        private const val CONFIDENT = 30f
        // 右=0度、下=90度、左=180度、上=-90度（画面座標）。
        private val AXES = floatArrayOf(0f, 180f, -90f, 0f, 90f)
        private fun angle(dx: Float, dy: Float) = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        private fun wrap(a: Float) = ((a + 540f) % 360f) - 180f
        fun baseline(dx: Float, dy: Float, minDistance: Float): Int =
            if (hypot(dx, dy) < minDistance) 0 else if (abs(dx) > abs(dy)) (if (dx < 0) 1 else 3) else (if (dy < 0) 2 else 4)
    }
}
