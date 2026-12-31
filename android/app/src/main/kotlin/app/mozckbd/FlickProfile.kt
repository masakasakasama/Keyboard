package app.mozckbd

import kotlin.math.*

/** 離れた位置での指の重なりを一時的に数える。順番に押すだけの入力は判別できない。 */
internal class TouchOverlap {
    private val recent = ArrayDeque<Boolean>()
    private var lastTouch: Long? = null

    fun record(at: Long, overlaps: Boolean): Boolean {
        val elapsed = lastTouch?.let { at - it }
        if (elapsed != null && elapsed !in 0L..3000L) clear()
        lastTouch = at
        recent.addLast(overlaps)
        if (recent.size > 24) recent.removeFirst()
        return recent.size >= 16 && recent.count { it } >= 4 && recent.takeLast(8).any { it }
    }

    fun clear() { recent.clear(); lastTouch = null }
}

/** かなフリックの方向と、タップとの境目を学ぶ。 */
class FlickProfile(saved: String = "") {
    private data class Stat(var n: Float = 0f, var sum: Float = 0f)
    private data class DistanceSample(val level: Int, val axis: Int, val ratio: Float, val tap: Boolean)
    private data class Sample(
        val direction: Int,
        val error: Float,
        val adjusted: Boolean = false,
        val tune: Boolean = false,
        val distance: DistanceSample? = null,
    )
    private data class DistanceStats(val taps: Stat = Stat(), val flicks: Stat = Stat())

    val tuner = DecisionTuner(saved.substringAfter("|", "").substringBefore("|"))
    private val distances = mutableMapOf<Pair<Int, Int>, DistanceStats>()
    private val stats = Array(5) { Stat() }
    // 教材にならないキーも並べ、削除のときに直前の入力だけを取り除く。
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
        saved.substringAfter('|', "").substringAfter('|', "").split(';').forEach { row ->
            val fields = row.split(',')
            if (fields.size != 6) return@forEach
            val level = fields[0].toIntOrNull()?.takeIf { it in 1..DISTANCE_LEVELS * 2 } ?: return@forEach
            val axis = fields[1].toIntOrNull()?.takeIf { it in 1..4 } ?: return@forEach
            val taps = readDistances(fields[2], fields[3], MIN_TAP, MAX_TAP) ?: return@forEach
            val flicks = readDistances(fields[4], fields[5], MIN_FLICK, MAX_FLICK) ?: return@forEach
            distances[level to axis] = DistanceStats(taps, flicks)
        }
    }

    /** 距離補正は軸の近く、方向補正は角度の境界付近で使う。 */
    fun direction(dx: Float, dy: Float, minDistance: Float, adaptive: Boolean, tune: Boolean = false, level: Int = 0, overlap: Boolean = false): Int {
        if (!adaptive) return baseline(dx, dy, minDistance)
        val axis = axis(dx, dy)
        val angle = angle(dx, dy)
        val factor = if (tune && level in 1..DISTANCE_LEVELS && abs(wrap(angle - AXES[axis])) <= DISTANCE_ANGLE) {
            val overlapFactor = if (overlap) distanceFactor(level + DISTANCE_LEVELS, axis) else null
            overlapFactor ?: distanceFactor(level, axis) ?: 1f
        } else 1f
        if (hypot(dx, dy) < minDistance * factor) return 0
        val raw = axis
        val limit = if (tune) tuner.flickLimit else MAX_SHIFT
        if (abs(wrap(angle - AXES[raw])) <= 45f - limit) return raw
        val learned = (1..4).filter { stats[it].n >= MIN_SAMPLES }
        if (learned.isEmpty()) return raw
        fun distance(d: Int): Float = abs(wrap(angle - AXES[d] - shift(d).coerceIn(-limit, limit)))
        // どちらとも言えない境界での反転を抑える（元の判定より3度以上近い場合だけ）。
        val best = (1..4).minBy { distance(it) }
        return if (distance(raw) - distance(best) > 3f) best else raw
    }

    /** 補正前の判定と一致する明確な操作だけを教材にする。 */
    fun typed(
        dx: Float,
        dy: Float,
        minDistance: Float,
        chosen: Int,
        tune: Boolean = false,
        level: Int = 0,
        peak: Float = 0f,
        overlap: Boolean = false,
    ) {
        val axis = axis(dx, dy)
        val length = hypot(dx, dy)
        val raw = if (length < minDistance) 0 else axis
        val error = wrap(angle(dx, dy) - AXES[axis])
        val distance = if (tune && level in 1..DISTANCE_LEVELS && chosen == raw && abs(error) <= DISTANCE_ANGLE)
            distanceSample(
                if (overlap) level + DISTANCE_LEVELS else level, axis, length / minDistance,
                peak / minDistance, raw == 0,
            )
        else null
        val teachAngle = raw != 0 && raw == chosen && abs(error) <= CONFIDENT
        val sample = Sample(if (teachAngle) raw else 0, if (teachAngle) error else 0f, raw != chosen, tune, distance)
        pending.addLast(sample)
        // 長い入力で未確定の情報が無限に増えないようにする。確定までは学習しない。
        if (pending.size > 256) pending.removeFirst()
    }

    fun neutral() { pending.addLast(Sample(0, 0f)); if (pending.size > 256) pending.removeFirst() }
    fun deleted(tune: Boolean = true): Boolean {
        val p = pending.removeLastOrNull() ?: return false
        if (tune && p.adjusted && p.tune) tuner.observe(false)
        return p.adjusted
    }
    fun discard() = pending.clear()
    fun confirmed(tune: Boolean = true) {
        while (pending.isNotEmpty()) {
            val p = pending.removeFirst()
            if (tune && p.tune) {
                if (p.adjusted) tuner.observe(true)
                p.distance?.let { sample ->
                    val group = distances.getOrPut(sample.level to sample.axis) { DistanceStats() }
                    add(if (sample.tap) group.taps else group.flicks, sample.ratio)
                }
            }
            if (p.direction == 0) continue
            add(stats[p.direction], p.error)
        }
    }

    private fun add(stat: Stat, value: Float) {
        if (stat.n >= MEMORY) {
            val decay = (MEMORY - 1) / MEMORY
            stat.n *= decay
            stat.sum *= decay
        }
        stat.n++
        stat.sum += value
    }

    private fun distanceSample(level: Int, axis: Int, ratio: Float, peak: Float, tap: Boolean): DistanceSample? {
        // 大きく動いて戻った操作や、判定境界に近い操作は教材にしない。
        val excursion = max(peak, ratio)
        if (tap && ratio in MIN_TAP..MAX_TAP && excursion <= MAX_TAP)
            return DistanceSample(level, axis, ratio, true)
        if (!tap && ratio in MIN_FLICK..3f && excursion <= ratio * 1.2f)
            return DistanceSample(level, axis, ratio.coerceAtMost(MAX_FLICK), false)
        return null
    }

    private fun distanceFactor(level: Int, axis: Int): Float? {
        val group = distances[level to axis] ?: return null
        if (group.taps.n < DISTANCE_SAMPLES || group.flicks.n < DISTANCE_SAMPLES) return null
        val midpoint = (group.taps.sum / group.taps.n + group.flicks.sum / group.flicks.n) / 2f
        // どちらの操作も十分に観測するまでは、感度の設定をそのまま使う。
        val adjustment = (midpoint - 1f) / 2f
        val limit = .1f * tuner.flickLimit / MAX_SHIFT
        return if (abs(adjustment) < .02f) 1f else 1f + adjustment.coerceIn(-limit, limit)
    }

    private fun readDistances(count: String, total: String, min: Float, max: Float): Stat? {
        val n = count.toFloatOrNull() ?: return null
        val sum = total.toFloatOrNull() ?: return null
        if (n !in 0f..MEMORY || sum !in n * min - .01f..n * max + .01f) return null
        return Stat(n, sum)
    }

    fun save(): String {
        val angular = (1..4).joinToString(";") { "${stats[it].n},${stats[it].sum}" }
        val distance = distances.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).joinToString(";") { (key, group) ->
            "${key.first},${key.second},${group.taps.n},${group.taps.sum},${group.flicks.n},${group.flicks.sum}"
        }
        return "$angular|${tuner.save()}|$distance"
    }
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
        // 保存上の 1〜10 は従来の感度、11〜20 は指の重なりを観測できた時の感度。
        private const val DISTANCE_LEVELS = 10
        private const val DISTANCE_ANGLE = 20f
        private const val DISTANCE_SAMPLES = 16f
        private const val MIN_TAP = .15f
        private const val MAX_TAP = .65f
        private const val MIN_FLICK = 1.25f
        private const val MAX_FLICK = 1.75f
        // 右=0度、下=90度、左=180度、上=-90度（画面座標）。
        private val AXES = floatArrayOf(0f, 180f, -90f, 0f, 90f)
        private fun angle(dx: Float, dy: Float) = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        private fun wrap(a: Float) = ((a + 540f) % 360f) - 180f
        private fun axis(dx: Float, dy: Float): Int =
            if (abs(dx) > abs(dy)) (if (dx < 0) 1 else 3) else (if (dy < 0) 2 else 4)
        fun baseline(dx: Float, dy: Float, minDistance: Float): Int =
            if (hypot(dx, dy) < minDistance) 0 else axis(dx, dy)
    }
}
