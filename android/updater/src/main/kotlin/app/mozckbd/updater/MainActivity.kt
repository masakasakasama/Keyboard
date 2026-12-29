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
    private lateinit var now: TextView; private lateinit var state: TextView; private lateinit var go: Button
    private val sp by lazy { getSharedPreferences("u", MODE_PRIVATE) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density; val pad = (20 * d).toInt()
        now = TextView(this).apply { textSize = 16f }
        state = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        go = Button(this).apply { text = "今すぐ確認して更新する"; isAllCaps = false; setOnClickListener { start() } }
        @Suppress("DEPRECATION") val auto = Switch(this).apply {
            text = "1日1回、自動で更新する"; textSize = 16f; isChecked = sp.getBoolean("auto", true); minHeight = (52 * d).toInt()
            setOnCheckedChangeListener { _, on -> sp.edit().putBoolean("auto", on).apply(); Updater.daily(this@MainActivity, on) }
        }
        val note = TextView(this).apply { textSize = 14f; text = "自動更新は、Wi-Fiにつながっていて、端末を使っていないときに行います。\n\n通信するのはこのアプリだけです。GitHubの配布欄から新しい版を取ってくるだけで、キーボードで打った内容には触れられません。" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
            for (v in listOf(now, state, go, auto, note)) addView(v, LinearLayout.LayoutParams(-1, -2)) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box) })
        Updater.daily(this, auto.isChecked)
    }
    override fun onResume() { super.onResume(); Updater.screen = this; version() }
    override fun onDestroy() { if (Updater.screen === this) Updater.screen = null; super.onDestroy() }

    private fun version() { val v = Updater.installed(this); now.text = if (v == 0L) "指キーボードはまだ入っていません" else "今の指キーボード：0.1.$v" }
    fun say(s: String) = runOnUiThread { state.text = s }
    fun done(s: String) = runOnUiThread { state.text = s; go.isEnabled = true; version() }

    private fun start() {
        if (!packageManager.canRequestPackageInstalls()) {
            say("次の画面で「この提供元を許可」をオンにして、戻ってからもう一度押してください")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return
        }
        go.isEnabled = false; say("確認しています…")
        thread { try { if (!Updater.run(this, ::say)) done("0.1.${Updater.installed(this)} が最新です") else runOnUiThread { go.isEnabled = true } } catch (e: Exception) { done("できませんでした：${e.message}") } }
    }
}
