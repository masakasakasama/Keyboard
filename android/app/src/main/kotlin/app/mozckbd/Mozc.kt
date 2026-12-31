package app.mozckbd

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** 変換操作は画面のスレッドから呼ぶ。辞書だけを引く次語検索は裏でも実行できる。 */
object Mozc {
    class Seg(val key: String, val value: String, val focus: Boolean)
    class Out(val preedit: List<Seg>, val cands: List<String>, val result: String?, val fixed: String? = null, val plain: List<String> = emptyList(), val fixes: List<String> = emptyList())

    @Volatile var ready = false
        private set
    private val EMPTY = Out(emptyList(), emptyList(), null)
    private val reader = Executors.newSingleThreadExecutor { task -> Thread(task, "Fude Japanese suggestions").apply { isDaemon = true } }

    @JvmStatic private external fun nativeInit(data: ByteArray, profile: ByteArray)
    @JvmStatic private external fun nativeEval(line: ByteArray): ByteArray
    @Synchronized private fun command(line: String): ByteArray? = if (ready) nativeEval(line.toByteArray()) else null

    @Synchronized fun init(data: File, profile: File) {
        if (ready) return
        profile.mkdirs()
        nativeInit(data.path.toByteArray(), profile.path.toByteArray())
        ready = true
    }

    fun readAhead(task: () -> Unit) { reader.execute { task() } }

    /** ahead の深さ1は、確定後の辞書だけを読み、変換セッションを変更しない。 */
    fun next(before: String): List<String> {
        val result = command("ahead\t${before.replace('\n', ' ').replace('\t', ' ')}\t1") ?: return emptyList()
        val o = JSONObject(String(result, Charsets.UTF_8))
        return o.getJSONArray("next").map { it as String }
    }
    /** 準備ができていないときや、エンジンが断ったときは null */
    fun eval(vararg args: String): Out? {
        val line = args.joinToString("\t") { it.replace('\n', ' ').replace('\t', ' ') }
        val result = command(line) ?: return null
        val o = JSONObject(String(result, Charsets.UTF_8))
        if (o.has("error")) return null
        if (!o.has("preedit")) return EMPTY
        return Out(
            o.getJSONArray("preedit").map { val a = it as JSONArray; Seg(a.getString(0), a.getString(1), a.optString(2) == "1") },
            o.getJSONArray("cands").map { it as String },
            if (o.has("result")) o.getString("result") else null,
            if (o.has("fixed")) o.getString("fixed") else null, at(o, "plain"), at(o, "fixes"),
        )
    }

    /** 候補の番号の並びを、候補の文字にする */
    private fun at(o: JSONObject, k: String): List<String> = o.optJSONArray(k)?.let { a -> val c = o.getJSONArray("cands"); List(a.length()) { c.getString(a.getInt(it)) } } ?: emptyList()
    private fun <T> JSONArray.map(f: (Any) -> T) = List(length()) { f(get(it)) }
}
