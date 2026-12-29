package app.mozckbd

import kotlin.math.abs
import kotlin.math.ln

/**
 * 見えない当たり判定。キーの見た目は変えない。
 *  点数 = −(キーの中心からの距離)² ＋ 次に来やすさ（上限つき） で、一番高いキーを選ぶ。
 *  中心は、本人の指のずれの平均だけ動かす（キー幅の42%まで）。
 *  全部のキーの点数を比べるので、隙間を押しても必ずどれかが反応する。
 */
class TouchModel {
    class Target(val id: String, val x: Float, val y: Float, val w: Float, val h: Float, val learn: Boolean)
    private class Stat(var n: Float = 0f, var dx: Float = 0f, var dy: Float = 0f)
    private class Pending(val id: String, val dx: Float, val dy: Float)

    private val stats = HashMap<String, Stat>()
    private val pending = ArrayDeque<Pending>()

    private fun offset(id: String): Pair<Float, Float> {
        val s = stats[id] ?: return 0f to 0f
        val k = 1 / (s.n + PRIOR)  // 回数が少ないうちは小さく効かせる
        return (s.dx * k).coerceIn(-MAX_OFFSET, MAX_OFFSET) to (s.dy * k).coerceIn(-MAX_OFFSET, MAX_OFFSET)
    }

    /** 本人の指のずれ（キー幅・高さに対する割合） */
    fun shiftOf(id: String) = offset(id)

    fun resolve(x: Float, y: Float, keys: List<Target>, prior: ((String) -> Float)?, personal: Boolean, power: Int = InputLevels.DEFAULT_PREDICTION): Target {
        // 削除や確定などのキーは、内側を押したらそのまま使う
        keys.firstOrNull { !it.learn && abs(x - it.x) < it.w * .42f && abs(y - it.y) < it.h * .42f }?.let { return it }
        val strength = InputLevels.prediction(power)
        return keys.maxBy { k ->
            val (ox, oy) = if (k.learn && personal) offset(k.id) else 0f to 0f
            val dx = (x - k.x) / k.w - ox; val dy = (y - k.y) / k.h - oy
            -(dx * dx + dy * dy) + if (k.learn && prior != null) (GAIN[strength] * prior(k.id)).coerceIn(-MAX_BIAS[strength], MAX_BIAS[strength]) else 0f
        }
    }

    fun typed(k: Target, x: Float, y: Float) {
        if (!k.learn) return
        pending.addLast(Pending(k.id, (x - k.x) / k.w, (y - k.y) / k.h))
        while (pending.size > 12) learn(pending.removeFirst())  // 12回あとまで消されなければ正しい入力とみなす
    }

    fun deleted() { pending.removeLastOrNull() }
    fun confirmed() { while (pending.isNotEmpty()) learn(pending.removeFirst()) }
    fun discard() = pending.clear()

    private fun learn(p: Pending) {
        if (abs(p.dx) > .9f || abs(p.dy) > .9f) return
        val s = stats.getOrPut(p.id) { Stat() }
        if (s.n >= MEMORY) { val k = (MEMORY - 1) / MEMORY; s.n *= k; s.dx *= k; s.dy *= k }  // 古い癖は少しずつ忘れる
        s.n += 1; s.dx += p.dx; s.dy += p.dy
    }

    fun save() = stats.entries.joinToString("\n") { (k, s) -> "$k\t${s.n}\t${s.dx}\t${s.dy}" }
    fun load(t: String) {
        stats.clear(); pending.clear()
        for (l in t.lines()) { val f = l.split('\t'); if (f.size == 4) stats[f[0]] = Stat(f[1].toFloat(), f[2].toFloat(), f[3].toFloat()) }
    }

    companion object {
        const val MAX_OFFSET = .42f
        const val PRIOR = 15f
        const val MEMORY = 200f
        // 従来の小・中・大の係数を2・3・5で正確に維持。6〜10は意図的に予測を強める。
        // 最大でもキー幅の42%相当の文脈バイアスに抑える（既存の個人位置補正とは別）。
        val GAIN = floatArrayOf(0f, .0125f, .025f, .05f, .07f, .09f, .106f, .122f, .138f, .154f, .17f)
        val MAX_BIAS = floatArrayOf(0f, .04f, .08f, .15f, .21f, .27f, .30f, .33f, .36f, .39f, .42f)
    }
}

/** 直前2回のキーから、次に来やすいキーの表 */
class KeyPrior(lines: Sequence<String>) {
    private val keys: List<String>
    private val table = HashMap<String, FloatArray>()

    init {
        val it = lines.iterator()
        keys = it.next().trim('\t').split(',')
        val even = ln(1f / keys.size)
        for (l in it) { val (c, v) = l.split('\t'); table[c] = FloatArray(keys.size).also { a -> v.split(',').forEachIndexed { i, s -> a[i] = -s.toFloat() / 10 - even } } }
    }

    fun after(prev: List<String>): (String) -> Float {
        val row = table[prev.takeLast(2).joinToString("")] ?: table[prev.lastOrNull() ?: "^"] ?: table["*"]
        return { k -> val i = keys.indexOf(k); if (i < 0 || row == null) 0f else row[i] }
    }
}
