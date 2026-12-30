package app.mozckbd.translate

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import io.github.yinvoker.foxlet.ExternalModel
import io.github.yinvoker.foxlet.Foxlet
import io.github.yinvoker.foxlet.LanguagePair
import io.github.yinvoker.foxlet.ModelFiles
import io.github.yinvoker.foxlet.ModelRetention
import io.github.yinvoker.foxlet.Threading
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.tukaani.xz.XZInputStream
import java.io.File

/**
 * キーボードから文章を受け取り、訳して返す。何も保存しない。
 * 受け取る: what=1, arg1=番号, data{text, to("ja"か"en")}
 * 返す:     what=1, arg1=同じ番号, data{text} または data{error}。準備に時間がかかるときは、先に data{wait}
 */
class TranslateService : Service() {
    private val worker by lazy { HandlerThread("translate").apply { start() } }
    private val messenger by lazy { Messenger(Handler(worker.looper) { m -> answer(m); true }) }
    override fun onBind(i: Intent): IBinder = messenger.binder
    override fun onDestroy() { worker.quitSafely(); super.onDestroy() }

    private fun answer(m: Message) {
        val to = m.replyTo ?: return; val id = m.arg1
        fun send(k: String, v: String) = try { to.send(Message.obtain(null, 1, id, 0).apply { data = Bundle().apply { putString(k, v) } }) } catch (e: RemoteException) {}
        try { send("text", Engine.translate(this, m.data.getString("text") ?: "", m.data.getString("to") == "ja") { send("wait", "1") }) }
        catch (e: Throwable) { send("error", e.message ?: e.javaClass.simpleName) }
    }
}

object Engine {
    /** 入っているモデル。値は Mozilla が公開している番号と同じか確かめたもの（fetch.sh も同じ値で確かめる） */
    private val FILES = mapOf(
        "enja" to mapOf(
            "model.enja.intgemm.alphas.bin" to "59ae659f9bb63e4f81f474fe3c03d3f4499434b5f9e779fab7c12a45f31fd562",
            "lex.50.50.enja.s2t.bin" to "edfb7eb47b98a2689b804ab3614c31b24f1257aa54b1154da3d85e1ae8152d9f",
            "srcvocab.enja.spm" to "970c98d174fc01e0339fbabbf45af36a4be3f26f819ec1a5ea1189f71e091889",
            "trgvocab.enja.spm" to "3b3d9f8f3a034d98d0a476f1794fa79c01e4e98a967ceb6777a66ba2d03ec1e1"),
        "jaen" to mapOf(
            "model.jaen.intgemm.alphas.bin" to "3a603e20bfe1be86071913f9e23ab5129075bc0a8490151020ac4821e4f17302",
            "lex.50.50.jaen.s2t.bin" to "525f412f0d210536c2933c78ae395fa0bf2b5ee6cc5dda61ebc2e79410ebaee4",
            "vocab.jaen.spm" to "5cb217758bae05877bb3f0c2f612e4e7c1e4cb03c10db11f4a47098d7ae62919"))
    private var fox: Foxlet? = null

    /** 初めて使う向きのモデルを取り出す。途中で止まっても、次にやり直せるよう、最後に名前を変える */
    private fun unpack(c: Context, dir: String, wait: () -> Unit): File {
        val to = File(c.noBackupFilesDir, dir); if (to.isDirectory) return to
        wait(); val tmp = File(c.noBackupFilesDir, "$dir.tmp"); tmp.deleteRecursively(); tmp.mkdirs()
        // 1つずつ解く。同時に解くとメモリが足りなくなる
        try { for (n in FILES.getValue(dir).keys) XZInputStream(c.assets.open("$n.xz")).use { i -> File(tmp, n).outputStream().use { i.copyTo(it, 1 shl 16) } } }
        catch (e: Throwable) {
            android.util.Log.w("TRANSLATE", "準備", e); tmp.deleteRecursively()
            throw IllegalStateException(if (e is OutOfMemoryError) "メモリが足りないため、準備できませんでした" else if (c.noBackupFilesDir.usableSpace < 100_000_000) "空き容量が足りないため、準備できませんでした" else "準備できませんでした（${e.javaClass.simpleName}）", e)
        }
        check(tmp.renameTo(to)) { "準備できませんでした" }
        return to
    }

    /** 改行はそのまま残す。空の行は訳さない */
    fun translate(c: Context, text: String, ja: Boolean, wait: () -> Unit): String {
        val dir = if (ja) "enja" else "jaen"
        // 1行を文に分けて訳し、つなぎ直す。空の行は訳さない
        val lines = text.split('\n').map { l -> Polish.split(l, ja) }; val todo = lines.flatten().filter { Polish.fixed(it, ja) == null }
        fun join(next: () -> String) = lines.joinToString("\n") { l -> l.joinToString(if (ja) "" else " ") { Polish.fixed(it, ja) ?: Polish.tidy(next(), ja) } }
        if (todo.isEmpty()) return join { "" }
        val d = unpack(c.applicationContext, dir, wait)
        return runBlocking {
            val f = fox ?: Foxlet.create(c.applicationContext) { translation { threading = Threading.Fixed(2); retention = ModelRetention.Idle(60.seconds) } }.also { fox = it }
            val m = ExternalModel(LanguagePair(if (ja) "en" else "ja", if (ja) "ja" else "en"), ModelFiles.fromDirectory(d).copy(expectedSha256 = FILES.getValue(dir)))
            val out = f.translator.translate(todo, m).iterator()
            join { out.next() }
        }
    }
}

/** 訳す前後の整え。訳す部品が苦手な、ごく短い決まり文句はここで返す */
object Polish {
    private val JA = mapOf("ok" to "OK", "okay" to "OK", "k" to "OK", "lol" to "笑", "thx" to "ありがとう", "ty" to "ありがとう", "np" to "いいよ", "omg" to "うわ", "yes" to "はい", "yeah" to "うん", "yep" to "うん", "no" to "いいえ", "nope" to "いや", "hi" to "こんにちは", "hello" to "こんにちは", "hey" to "やあ", "bye" to "またね", "sure" to "いいよ", "i miss you" to "会いたい", "good night" to "おやすみ", "good morning" to "おはよう", "on my way" to "今向かってる", "omw" to "今向かってる", "wya" to "今どこ？", "where are you" to "今どこ？", "brb" to "すぐ戻る", "idk" to "わからない")
    private val EN = mapOf("了解" to "Got it", "了解です" to "Got it", "おけ" to "OK", "ok" to "OK", "おつかれ" to "Good work today", "お疲れ" to "Good work today", "お疲れ様" to "Good work today", "お疲れ様です" to "Good work today", "お疲れさまです" to "Good work today", "よろしく" to "Thanks", "よろしくお願いします" to "Thank you in advance", "今どこ" to "Where are you now?", "うん" to "Yeah", "はい" to "Yes", "いいえ" to "No", "おはよう" to "Good morning", "おやすみ" to "Good night", "またね" to "See you", "ごめん" to "Sorry", "すみません" to "Sorry", "ありがとう" to "Thank you", "いただきます" to "Let's eat", "ごちそうさまでした" to "Thank you for the meal", "行ってきます" to "I'm off", "ただいま" to "I'm home", "おかえり" to "Welcome back")
    private val AFTER = Regex("(?<=[。！？!?])(?=[^。！？!?」』）)\\s])")
    fun split(l: String, ja: Boolean) = if (l.isBlank()) emptyList() else if (ja) listOf(l.trim()) else l.trim().split(AFTER).map { it.trim() }.filter { it.isNotEmpty() }
    fun fixed(s: String, ja: Boolean): String? {
        val end = s.takeLastWhile { it in "。.!！?？" }; val body = s.dropLast(end.length).trim(); val o = (if (ja) JA else EN)[body.lowercase()] ?: return null
        val ask = end.any { it in "?？" }; val hey = end.any { it in "!！" }
        return if (o.last() in "?？") o else o + (if (ask) (if (ja) "？" else "?") else if (hey) (if (ja) "！" else "!") else if (end.isNotEmpty()) (if (ja) "。" else ".") else "")
    }
    fun tidy(t: String, ja: Boolean): String {
        val s = t.trim()
        if (ja) return s.replace(Regex("(?<=[^\\x00-\\x7F])\\s*\\?"), "？").replace(Regex("(?<=[^\\x00-\\x7F])\\s*!"), "！").replace(Regex("(?<=[。！？])\\s+"), "")
        return s.replaceFirstChar { it.uppercase() }.replace(Regex("\\bi(?=[ '’])"), "I")
    }
}
