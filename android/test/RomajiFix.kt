package app.mozckbd
// ローマ字の打ち間違い: RomajiFix <lib.so> <mozc.data> <kana.lm> <問題 かなTAB表記>  種類ごとに1か所間違えて、3番目までに正解が出るか
import java.io.File
import java.util.Random
fun main(a: Array<String>) {
    System.load(a[0]); Mozc.init(File(a[1]), File.createTempFile("mzr", "").apply { delete() }); Mozc.eval("fixdata", a[2])
    val f = Romaji.javaClass.getDeclaredField("map").apply { isAccessible = true }; @Suppress("UNCHECKED_CAST") val m = f.get(Romaji) as Map<String, String>
    val inv = HashMap<String, String>(); for ((k, v) in m.entries.sortedBy { it.key }) if (k[0] !in "xl" && (v !in inv || k.length < inv[v]!!.length)) inv[v] = k
    inv["ん"] = "nn"; inv["ー"] = "-"; for ((k, v) in m) if (v == "ぁぃぅぇぉゃゅょっ".find { it.toString() == v }?.toString()) inv.putIfAbsent(v, k)
    fun rom(s: String): String { val o = StringBuilder(); var i = 0; while (i < s.length) { if (s[i] == 'っ' && i + 1 < s.length) { val r = rom(s.substring(i + 1)); if (r[0] !in "aiueon-") return o.append(r[0]).append(r).toString() }
        val n = if (i + 2 <= s.length && s.substring(i, i + 2) in inv) 2 else 1; o.append(inv[s.substring(i, i + n)] ?: "?"); i += n }; return o.toString() }
    val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    val q = File(a[3]).readLines().map { it.split('\t') }.map { Triple(rom(it[0]), it[0], it[1].split('|')) }.filter { '?' !in it.first && Romaji.finish(Romaji.convert(it.first)) == it.second }
    println("${q.size}問"); var tm = 0L; var keys = 0
    for (kind in listOf("なし", "隣", "2回", "入替", "抜け")) for (on in listOf(false, true)) {
        val r = Random(5); var n = 0; var one = 0; var three = 0; val ng = ArrayList<String>()
        for ((s, _, g) in q) {
            var x = s; var t = 0
            while (kind != "なし" && x == s && t++ < 50) { val i = r.nextInt(s.length - 1) + 1; val ch = s[i]
                x = when (kind) { "隣" -> { val y = rows.first { ch in it || ch == '-' }; val p = y.indexOf(ch); if (p < 0) s else s.substring(0, i) + y[(p + if (r.nextBoolean()) 1 else -1).coerceIn(0, y.length - 1)] + s.substring(i + 1) }
                    "2回" -> s.substring(0, i) + ch + s.substring(i); "入替" -> s.substring(0, i - 1) + ch + s[i - 1] + s.substring(i + 1); else -> s.substring(0, i) + s.substring(i + 1) }
                if (Romaji.finish(Romaji.convert(x)) == Romaji.finish(Romaji.convert(s))) x = s }
            if (kind != "なし" && x == s) continue
            val t0 = System.nanoTime(); Mozc.eval("new"); val k = Romaji.finish(Romaji.convert(x))
            if (on) Romaji.fixes(x).let { if (it.isEmpty()) Mozc.eval("fix", "0") else Mozc.eval("roman", *it.toTypedArray()) } else Mozc.eval("fix", "0")
            val c = Mozc.eval("type", k)!!.cands.take(3); Mozc.eval("cancel"); if (on) { tm += System.nanoTime() - t0; keys++ }
            n++; if (c.take(1).any { it in g }) one++; if (c.any { it in g }) three++ else ng += "$x→${g[0]} $c"
        }
        println("$kind ${if (on) "推測あり" else "推測なし"} $n 1番目 ${100 * one / n}% 3番目まで ${100 * three / n}%" + if (on) "\n   × " + ng.take(5).joinToString(" / ") else "")
    }
    println("1回 %.1f ms".format(tm / 1e6 / keys))
}
