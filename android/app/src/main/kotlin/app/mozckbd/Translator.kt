package app.mozckbd

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException

/** 翻訳の追加アプリ（app.mozckbd.translate）に訳してもらう。同じ端末の中だけでやり取りする */
class Translator(private val c: Context, private val got: (State, String) -> Unit) {
    enum class State { WAIT, DONE, ERROR, MISSING }
    companion object {
        const val PKG = "app.mozckbd.translate"; const val UPDATER = "app.mozckbd.updater"
        const val UPDATER_APK = "https://github.com/masakasakasama/Keyboard/releases/download/yubi/yubi-updater.apk"
        /** ひらがな・カタカナ・漢字があれば日本語とみなす */
        fun japanese(s: String) = s.any { it in 'ぁ'..'ヿ' || it in '一'..'鿿' || it == '々' }
        /** 翻訳アプリを配布欄に置いている。false なら、入っている人にだけ翻訳を見せる */
        var offer = true
        fun available(c: Context) = offer || installed(c)
        /** 「翻訳を追加する」がまだ無い、古い更新アプリ（3 より前）が入っている。版1は自分を新しくできないので、ブラウザで取り直してもらう */
        fun oldUpdater(c: Context) = runCatching { c.packageManager.getPackageInfo(UPDATER, 0).longVersionCode < 3 }.getOrDefault(false)
        fun installed(c: Context, p: String = PKG) = runCatching { c.packageManager.getPackageInfo(p, 0) }.isSuccess
    }
    private class Ask(val text: String, val ja: Boolean)
    private var remote: Messenger? = null; private var bound = false; private var id = 0
    private var busy = false; private var next: Ask? = null
    private val back = Messenger(Handler(Looper.getMainLooper()) { m -> reply(m); true })
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) { remote = Messenger(b); busy = false; send() }
        // 訳している途中で相手が落ちた。同じ文を送り直すと繰り返すので、知らせるだけにする
        override fun onServiceDisconnected(n: ComponentName) { remote = null; if (busy) { busy = false; got(State.ERROR, "") } }
    }

    fun ask(text: String) {
        if (!installed(c)) { got(State.MISSING, ""); return }
        next = Ask(text, !japanese(text))
        if (!bound) {
            bound = runCatching { c.bindService(Intent().setComponent(ComponentName(PKG, "$PKG.TranslateService")), conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            if (!bound) { runCatching { c.unbindService(conn) }; next = null; got(State.ERROR, "") }
        } else send()
    }
    /** 訳している間に打った分は、最後のものだけを次に送る */
    private fun send() {
        val r = remote ?: return; val a = next ?: return; if (busy) return
        next = null; busy = true
        try { r.send(Message.obtain(null, 1, ++id, 0).apply { replyTo = back; data = Bundle().apply { putString("text", a.text); putString("to", if (a.ja) "ja" else "en") } }) }
        catch (e: RemoteException) { busy = false; got(State.ERROR, "") }
    }
    private fun reply(m: Message) {
        if (!bound || m.arg1 != id) return
        val d = m.data
        if (d.containsKey("wait")) { got(State.WAIT, ""); return }
        busy = false
        if (next != null) { send(); return }
        val t = d.getString("text"); if (t != null) got(State.DONE, t) else got(State.ERROR, d.getString("error") ?: "")
    }
    fun close() { next = null; busy = false; id++; if (bound) { bound = false; remote = null; runCatching { c.unbindService(conn) } } }
}
