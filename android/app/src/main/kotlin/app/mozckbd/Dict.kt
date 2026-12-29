package app.mozckbd

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** 意味を調べる辞書（英和・和英）。見出しの順に並んだファイルを二分探索で引く。通信はしない */
class Dict(f: File) {
    /** put は、文章に入れる言葉（英和なら見出し、和英なら英語） */
    class Entry(val head: String, val english: Boolean, val put: String, val text: String)
    private val b: ByteBuffer = RandomAccessFile(f, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
    private val n = b.limit()
    private fun start(p: Int): Int { var i = p; while (i > 0 && b.get(i - 1) != NL) i--; return i }
    private fun end(p: Int): Int { var i = p; while (i < n && b.get(i) != NL) i++; return i }
    private fun compare(at: Int, k: ByteArray): Int {
        for (i in k.indices) { val c = b.get(at + i); if (c == TAB) return -1; val d = (c.toInt() and 255) - (k[i].toInt() and 255); if (d != 0) return d }
        return if (b.get(at + k.size) == TAB) 0 else 1
    }
    private fun line(at: Int) = ByteArray(end(at) - at).also { for (i in it.indices) it[i] = b.get(at + i) }.toString(Charsets.UTF_8).split('\t').let { Entry(it[0], it[1] == "e", it[2], it[3].replace("\\n", "\n")) }
    private fun find(k: ByteArray): Int { var lo = 0; var hi = n; while (lo < hi) { val m = start((lo + hi) / 2); if (compare(m, k) < 0) lo = end(m) + 1 else hi = m }; return lo }
    private fun exact(q: String): List<Entry> { val k = q.toByteArray(); var p = find(k); val out = ArrayList<Entry>(); while (p < n && out.size < 12 && compare(p, k) == 0) { out += line(p); p = end(p) + 1 }; return out }

    /** そのもの → 元の形（went ではなく goes→go、食べました→食べる） → 続きのある見出し の順 */
    fun look(text: String): List<Entry> {
        val q = text.trim().trim('。', '、', '.', ',', '?', '!', '？', '！', '"').lowercase().replace('’', '\''); if (q.isEmpty() || q.length > 60) return emptyList()
        val out = ArrayList(exact(q)); if (out.isEmpty()) bases(q).firstNotNullOfOrNull { exact(it).ifEmpty { null } }?.let(out::addAll)
        val k = q.toByteArray(); var p = find(k); var seen = 0
        while (p < n && out.size < 14 && seen++ < 40) { if (!line(p).head.startsWith(q)) break; if (compare(p, k) != 0) out += line(p); p = end(p) + 1 }
        return out.distinctBy { it.head + it.text }.distinctBy { it.text }
    }
    private fun bases(q: String): List<String> {
        if (q.all { it.code < 128 }) return buildList {
            for ((a, z) in listOf("ies" to "y", "ied" to "y", "es" to "", "s" to "", "ing" to "", "ing" to "e", "ed" to "", "ed" to "e", "er" to "", "er" to "e", "est" to "", "est" to "e", "ly" to "", "'s" to "")) if (q.endsWith(a) && q.length > a.length + 1) { val s = q.dropLast(a.length); add(s + z); if (z.isEmpty() && s.length > 2 && s.last() == s[s.length - 2]) add(s.dropLast(1)) }
        }
        return buildList {
            for ((a, z) in listOf("しました" to "する", "します" to "する", "している" to "する", "して" to "する", "した" to "する", "って" to "う つ る く", "った" to "う つ る く", "んで" to "む ぶ ぬ", "んだ" to "む ぶ ぬ", "いて" to "く", "いた" to "く", "いで" to "ぐ", "いだ" to "ぐ", "して" to "す", "した" to "す", "かった" to "い", "くない" to "い", "くて" to "い", "く" to "い", "な" to "", "に" to "", "だ" to "", "です" to "")) if (q.endsWith(a)) for (x in z.split(' ')) add(q.dropLast(a.length) + x)
            for (a in listOf("ませんでした", "ました", "ません", "ます", "たい", "なかった", "ない", "ている", "てる", "れば", "た", "て")) if (q.endsWith(a) && q.length > a.length) { val s = q.dropLast(a.length); add(s + "る"); val i = "いきしちにびみりぎえけせてねべめれげあかさたなばまらがわ".indexOf(s.last()); if (i >= 0) add(s.dropLast(1) + "うくすつぬぶむるぐうくすつぬぶむるぐうくすつぬぶむるぐう"[i]) }
        }
    }
    companion object { private const val NL = '\n'.code.toByte(); private const val TAB = '\t'.code.toByte() }
}
