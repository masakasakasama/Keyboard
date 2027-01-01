package app.mozckbd

import java.io.File

/**
 * 本人の言い回しを覚えて、続きを先に出す。端末の中のファイルにだけ置く。
 * 確定した区切りごとに並びを覚え、後で消した部分は覚えない。2回以上使ったものだけを候補にする。
 */
class Habits(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private class V(var n: Int, var t: Long)
    private val map = LinkedHashMap<String, LinkedHashMap<String, V>>()   // 直前の言葉 → 続き → 回数
    private val buf = ArrayList<String>()                                 // 今の文で確定した区切り
    private var dirty = false

    init {
        runCatching { if (file.exists()) file.readLines().forEach { l -> val f = l.split('\t'); if (f.size == 4 && f[0] != "^") map.getOrPut(f[0]) { LinkedHashMap() }[f[1]] = V(f[2].toInt(), f[3].toLong()) } }
    }

    /** 確定した。before は、その直前の文章 */
    fun add(s: String, before: String) {
        if (buf.isNotEmpty() && !before.endsWith(buf.last().takeLast(8))) learn()  // カーソルを動かして別の所に書いた
        if (s == "\n" || s.length > 24 || '\n' in s || SECRET.containsMatchIn(s)) { learn(); return }
        buf += s
        if (s.trimEnd().lastOrNull()?.let { it in END } == true) learn()
    }

    /** 後ろから n 字消した */
    fun cut(n: Int) { var k = n; while (k > 0 && buf.isNotEmpty()) { val l = buf.removeAt(buf.size - 1); if (l.length > k) buf += l.dropLast(k); k -= l.length } }

    /** 文が終わった・送った・欄を離れた */
    fun learn() {
        val b = buf.toList(); buf.clear(); if (b.isEmpty()) return
        for (i in 0 until b.size + 0) for (len in 1..5) {
            if (i + len > b.size) break
            val next = b.subList(i, i + len).joinToString(""); if (next.length > 30 || next.isBlank()) break
            if (i == 0) continue
            put(b[i - 1], next)
            if (i > 1) put(b[i - 2] + b[i - 1], next)
        }
        dirty = true
    }
    private fun put(k: String, v: String) {
        if (k.isBlank() || k.length > 24) return
        val m = map.remove(k) ?: LinkedHashMap(); map[k] = m  // 最近使ったものを後ろへ
        val x = m.getOrPut(v) { V(0, 0) }; x.n++; x.t = now()
        if (m.size > 60) m.remove(m.entries.minBy { it.value.n * 1e15 + it.value.t }.key)
        if (map.size > 4000) map.remove(map.keys.first())
    }

    /** before の続きとして、本人がよく書くもの。長くまとめて書いているものを先に */
    fun next(before: String, max: Int = 3, times: Int = 2): List<String> {
        val out = ArrayList<String>()
        fun from(m: Map<String, V>?) {
            val c = m?.entries?.filter { it.value.n >= times && it.key.trim() !in MARKS } ?: return
            // 短いものは、それを含む長いものとほぼ同じ回数なら出さない（お世話 と お世話になっております）
            c.filter { a -> c.none { b -> b.key.length > a.key.length && b.key.startsWith(a.key) && b.value.n * 10 >= a.value.n * 7 } }
                .sortedByDescending { it.value.n * (1 + .05 * it.key.length) + if (now() - it.value.t < 7 * 86400_000L) .5 else 0.0 }
                .forEach { val s = it.key.trim(); if (s !in out) out += s }
        }
        // 文の始めには、前に書き始めた言葉を出さない（次に何を書くかの手がかりがなく、関係のない言葉が並ぶだけになる）
        if (before.isEmpty() || before.trimEnd().lastOrNull()?.let { it in END } == true) return out
        for (n in minOf(24, before.length) downTo 2) { if (out.size >= max) break; from(map[before.takeLast(n)]) }
        return out.take(max)
    }

    /** その言葉を使ったものを、前の言葉・続きのどちらにあっても全部消す。英字は大文字小文字を区別せず、単語の切れ目で探す */
    fun remove(w: String): Boolean {
        val latin = w.isNotEmpty() && w.all { it.code < 0x250 }
        // 1字の言葉は「生」で「先生」を消さないように、確定した区切りとして使ったものだけ
        val parts = if (w.length == 1) (map.keys + map.values.flatMap { it.keys }).mapTo(HashSet()) { it.trim() } else emptySet()
        fun hit(s: String): Boolean {
            if (s.trim().equals(w, true)) return true
            var i = s.indexOf(w, 0, true)
            while (i >= 0) {
                val a = s.substring(0, i); val b = s.substring(i + w.length)
                if (if (latin) !(a.lastOrNull()?.isLetterOrDigit() == true && a.last().code < 0x250 && w[0].isLetterOrDigit()) && !(b.firstOrNull()?.isLetterOrDigit() == true && b[0].code < 0x250 && w.last().isLetterOrDigit())
                    else w.length > 1 || (a.isBlank() || a.trim() in parts) && (b.isBlank() || b.trim() in parts)) return true
                i = s.indexOf(w, i + 1, true)
            }
            return false
        }
        val n = buf.size + map.values.sumOf { it.size }
        buf.removeAll(::hit); map.keys.removeAll(::hit)
        map.values.forEach { m -> m.keys.removeAll(::hit) }; map.values.removeAll { it.isEmpty() }
        return (n != buf.size + map.values.sumOf { it.size }).also { if (it) dirty = true }
    }

    fun save() {
        if (!dirty) return; dirty = false
        val s = buildString { for ((k, m) in map) for ((v, x) in m) append(k).append('\t').append(v).append('\t').append(x.n).append('\t').append(x.t).append('\n') }
        runCatching { val t = File(file.path + ".new"); t.writeText(s); t.renameTo(file) }
    }
    fun clear() { map.clear(); buf.clear(); dirty = false; file.delete() }
    fun forget() { buf.clear() }

    companion object {
        private const val END = "。！？!?\n"
        private val MARKS = setOf("、", "。", "！", "？", ".", ",", "!", "?", "")
        /** 番号・メールアドレスのようなものは覚えない */
        private val SECRET = Regex("[0-9０-９]{4,}|@|://|\t")
    }
}

/** 直前にコピーした文に出てくる言葉。読みをつけておき、打ち始めに合えば候補に出す */
class CopyWords {
    class W(val text: String, val yomi: String)
    var words: List<W> = emptyList(); private set
    private var from = ""

    /** text が null なら忘れる。reverse は、漢字を読みに直す */
    fun set(text: String?, reverse: (String) -> List<Pair<String, String>>) {
        val t = text?.take(400) ?: ""; if (t == from) return
        from = t; val out = LinkedHashMap<String, String>()
        for (m in TERM.findAll(t)) {
            if (out.size >= 24) break
            val w = m.value.trim('・', 'ー'); if (w.length < 2 || w.length > 16) continue
            if (w.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "'.-&" }) { if (w.length > 2 && (w[0].isUpperCase() || w.any(Char::isDigit))) out[w] = w.lowercase(); continue }
            if (w.all { it.isDigit() || it in ":：" }) continue
            val seg = reverse(w); if (seg.sumOf { it.second.length } != w.length || seg[0].second[0] != w[0]) continue  // 読めなかった
            out[w] = seg.joinToString("") { it.first }
            if (seg.size > 1) for ((y, s) in seg) if (s.length > 1 && s in w) out.putIfAbsent(s, y)
        }
        words = out.map { W(it.key, it.value) }
    }
    fun remove(w: String): Boolean { val n = words.size; words = words.filter { !it.text.contains(w, true) }; return n != words.size }
    /** 打ったかな・英字で始まるもの */
    fun match(typed: String, max: Int = 2): List<String> { val t = typed.lowercase(); return if (t.length < 2) emptyList() else words.filter { it.yomi.startsWith(t) }.map { it.text }.take(max) }
    companion object { private val TERM = Regex("[A-Za-z][A-Za-z0-9'&.-]*[A-Za-z0-9]|[0-9]{1,2}[:：][0-9]{2}|[0-9]{0,4}[一-鿿々ァ-ヺー・]+") }
}
