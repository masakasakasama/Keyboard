package app.mozckbd.translate

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.*
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 本物の Android の上で、キーボードと同じやり方で訳してもらう */
@RunWith(AndroidJUnit4::class)
class TranslateTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val got = LinkedBlockingQueue<Bundle>()
    private val back = Messenger(Handler(Looper.getMainLooper()) { m -> got.put(Bundle(m.data).apply { putInt("id", m.arg1) }); true })
    private var n = 0

    @Test fun translate() {
        val p = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toList() ?: emptyList<String>()
        assertFalse("通信の権限", "android.permission.INTERNET" in p)
        val b = LinkedBlockingQueue<IBinder>()
        assertTrue(c.bindService(Intent(c, TranslateService::class.java), object : ServiceConnection { override fun onServiceConnected(x: ComponentName, i: IBinder) = b.put(i); override fun onServiceDisconnected(x: ComponentName) {} }, Context.BIND_AUTO_CREATE))
        val s = Messenger(b.poll(20, TimeUnit.SECONDS)!!)
        fun ask(t: String, to: String): String {
            val id = ++n; val at = SystemClock.elapsedRealtime(); var waited = false
            s.send(Message.obtain(null, 1, id, 0).apply { replyTo = back; data = Bundle().apply { putString("text", t); putString("to", to) } })
            while (true) { val r = got.poll(240, TimeUnit.SECONDS)!!; assertEquals(id, r.getInt("id")); if (r.containsKey("wait")) { waited = true; continue }; assertNull(r.getString("error")); val o = r.getString("text")!!
                Log.i("TRANSLATE", "$to ${SystemClock.elapsedRealtime() - at}ms${if (waited) " 準備あり" else ""} | ${t.replace("\n", "⏎")} → ${o.replace("\n", "⏎")}"); return o }
        }
        fun has(o: String, vararg w: String) = assertTrue(o, w.any { o.lowercase().contains(it) })
        has(ask("おはようございます。", "en"), "good morning")
        has(ask("明日の会議は3時からに変更してもらえますか？", "en"), "meeting")
        has(ask("I'm running late. Can we meet at 7 instead?", "ja"), "7")
        has(ask("Thank you for your help.", "ja"), "ありがとう", "感謝")
        val lines = ask("ありがとう。\n\nまた明日！", "en").split('\n'); assertEquals(lines.toString(), 3, lines.size); assertEquals("", lines[1])
        for (t in listOf("今日は疲れたから早く寝るね", "駅に着いたら連絡して", "この前はごちそうさまでした。次は私が払います！", "了解です", "電車が遅れているので、10分ほど遅刻しそうです。すみません。", "資料を添付しましたので、ご確認をお願いいたします。", "お疲れ様です", "めっちゃうまい😂")) ask(t, "en")
        for (t in listOf("What time do you want to eat?", "Sorry, I can't make it tonight.", "lol that's hilarious", "Could you send me the address of the restaurant?", "Your package has been delivered to the front desk.", "Let me know if you have any questions.", "I miss you", "ok")) ask(t, "ja")
        assertEquals("OK", ask("ok", "ja")); assertEquals("Got it.", ask("了解です。", "en")); assertEquals("会いたい！", ask("I miss you!", "ja"))
        val two = ask("この前はごちそうさまでした。次は私が払います！", "en"); assertTrue(two, Regex("[.!] [A-Z]").containsMatchIn(two)); assertTrue('？' in ask("Can you come? I have two tickets.", "ja"))
        ask("明日の会議、3時からでもいいですか？", "en"); ask("ごめん、今日行けなくなった", "en"); ask("荷物が届いていないのですが、確認していただけますか？", "en"); ask("Check https://example.com for details", "ja")
        assertEquals("", ask("", "en")); assertEquals("", ask(" \n ", "ja").trim())
    }
}
