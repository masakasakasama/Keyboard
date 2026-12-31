package app.mozckbd.updater

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var now: TextView; private lateinit var state: TextView; private lateinit var go: Button; private lateinit var tr: Button; private lateinit var trNote: TextView
    private lateinit var log: TextView
    private val sp by lazy { getSharedPreferences("u", MODE_PRIVATE) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density; val pad = (20 * d).toInt()
        now = TextView(this).apply { textSize = 16f }
        state = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        go = Button(this).apply { text = "今すぐ確認して更新する"; isAllCaps = false; setOnClickListener { start() } }
        tr = Button(this).apply { text = "翻訳を追加する"; isAllCaps = false; setOnClickListener { translate() } }
        trNote = TextView(this).apply { textSize = 14f; setPadding(0, 0, 0, pad / 2) }
        @Suppress("DEPRECATION") val auto = Switch(this).apply {
            text = "1日1回、自動で更新する"; textSize = 16f; isChecked = sp.getBoolean("auto", true); minHeight = (52 * d).toInt()
            setOnCheckedChangeListener { _, on -> sp.edit().putBoolean("auto", on).apply(); Updater.daily(this@MainActivity, on) }
        }
        val note = TextView(this).apply { textSize = 14f; text = "自動更新は、Wi-Fiにつながっていて、端末を使っていないときに行います。\n\n通信するのはこのアプリだけです。GitHubの配布欄から新しい版を取ってくるだけで、キーボードで打った内容には触れられません。" }
        log = TextView(this).apply { textSize = 14f; setPadding(0, pad, 0, 0); text = sp.getString("changes", null)?.let(::history) ?: "" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
            for (v in listOf(now, state, go, auto, tr, trNote, note, log)) addView(v, LinearLayout.LayoutParams(-1, -2)) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box) })
        Updater.daily(this, auto.isChecked)
    }
    override fun onResume() { super.onResume(); Updater.screen = this; version(); changes() }
    private fun history(s: String) = "版ごとの変更\n\n$s"
    /** 配布欄の変更の一覧を読む。届かなければ、前に読んだものを出したままにする */
    private fun changes() { thread { try { val s = Source.changes(); sp.edit().putString("changes", s).apply(); runOnUiThread { log.text = history(s) } } catch (e: Exception) {} } }
    override fun onDestroy() { if (Updater.screen === this) Updater.screen = null; super.onDestroy() }

    private fun version() { val v = Updater.installed(this); now.text = if (v == 0L) "Fude はまだ入っていません" else "今のキーボード：0.1.$v"
        val t = Updater.installed(this, Updater.TRANSLATE) > 0
        tr.visibility = if (t || v == 0L || !Updater.offer) android.view.View.GONE else android.view.View.VISIBLE
        trNote.text = if (t) "翻訳：追加済み。キーボードの上の「文A」の印から使えます。" else if (v == 0L || !Updater.offer) "" else "約75MBをダウンロードします（最初の1回だけ）。端末の容量は約190MB使います。Wi-Fiがおすすめです。途中で切れても続きから始まります。訳すのは端末の中だけです。"
    }
    fun say(s: String) = runOnUiThread { state.text = s }
    fun done(s: String) = runOnUiThread { state.text = s; go.isEnabled = true; tr.isEnabled = true; version() }

    private var more = false   // 入れ終わったら、続けて次（この更新アプリ自身）も確かめる
    private fun start() { more = false; work { if (Updater.run(this, say = ::say)) { more = true; null } else "0.1.${Updater.installed(this)} が最新です" } }
    /** 入れ終わった。キーボードの後は、押し直さなくても更新アプリ自身まで新しくする */
    fun installed() { if (!more) done("入れました") else runOnUiThread { version(); start() } }
    private fun translate() { more = false; work { if (Updater.translate(this, ::say)) null else "翻訳はもう入っています" } }
    /** 裏で行う。入れ始めたら null、することが無ければその知らせを返す */
    private fun work(f: () -> String?) {
        if (!packageManager.canRequestPackageInstalls()) {
            say("次の画面で「この提供元を許可」をオンにして、戻ってからもう一度押してください")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return
        }
        go.isEnabled = false; tr.isEnabled = false; say("確認しています…")
        thread { try { val s = f(); if (s != null) done(s) else runOnUiThread { go.isEnabled = true; tr.isEnabled = true } } catch (e: Exception) { done("できませんでした：${e.message}") } }
    }
}
