package app.mozckbd

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var box: LinearLayout
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = Prefs(this)
        val pad = (20 * dp).toInt()
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad * 2) }
        setContentView(ScrollView(this).apply { addView(box); fitsSystemWindows = true })
        title = getString(R.string.app_name)

        head("使い始める")
        btn("1. キーボードを有効にする") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        btn("2. このキーボードに切り替える") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        box.addView(EditText(this).apply { hint = "ここで試せます"; id = R.id.trial; minLines = 2 })

        head("入力")
        sw("日本語をローマ字（QWERTY）で打つ", prefs.qwertyJa) { prefs.qwertyJa = it }
        sw("英語の打ち間違いを空白・確定時に自動で直す", prefs.enFix) { prefs.enFix = it }
        sw("英語の前後の文脈で確定した語も見直す", prefs.contextFix) { prefs.contextFix = it }
        note("入力済みの語も後続の最大2語から見直します。変更は赤色で表示し、↩で元に戻せます。")
        sw("キーを押したときに振動する", prefs.haptic) { prefs.haptic = it }
        note("キーの高さ"); bar(44, 70, prefs.height) { prefs.height = it }
        note("キーボードの横幅（左がせまい）"); bar(60, 100, prefs.wide) { prefs.wide = it }

        head("指に合わせる")
        note("キーの見た目は変えずに、反応する範囲だけを動かします。右手・左手・両手で別々に覚えます。")
        note("次に来やすいキーを押しやすくする強さ")
        box.addView(RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL
            listOf("なし", "小", "中", "大").forEachIndexed { i, n -> addView(RadioButton(context).apply { text = n; id = 100 + i; textSize = 16f; minHeight = (48 * dp).toInt() }, RadioGroup.LayoutParams(0, -2, 1f)) }
            check(100 + prefs.keyPower); setOnCheckedChangeListener { _, id -> prefs.keyPower = id - 100 }
        })
        note("大きいほど隣のキーを押しにくくなり、珍しい言葉では外しやすくなります。境目が動くのは最大でキー幅の 小8%・中15%・大27% です。")
        sw("自分の指のずれに合わせる", prefs.personal) { prefs.personal = it }
        sw("フリック方向も自分の指に合わせる", prefs.flickAdaptive) { prefs.flickAdaptive = it }
        note("確定した、はっきりした方向のフリックを左右・両手別に覚えます。十分な回数が集まってから境界だけを最大12度補正します。中央タップの距離は従来どおりです。")
        sw("補正の強さを自動調整する", prefs.autoTune) { prefs.autoTune = it; refreshCounters() }
        note("方向補正と英語の文脈補正を、確定前の削除・取消などの結果から24件ずつ別々に評価し、弱めたり元の強さに戻したりします。設定した上限を超えません。")
        btn("自動調整を初期状態に戻す") { ask("補正の強さを初期状態に戻しますか？") { prefs.resetTuning(); refreshCounters() } }
        for ((id, n) in listOf("both" to "両手", "right" to "右手", "left" to "左手")) btn("指のずれの学習を消す（$n）") { ask("$n の指のずれの学習を消しますか？") { prefs.clearTouch(id) } }

        head("入力の計測")
        sw("入力精度の計測を端末に記録する", prefs.inputStats) { prefs.inputStats = it; refreshCounters() }
        note("文字・座標・入力先は記録しません。シークレットと学習禁止の欄は対象外です。削除回数は誤入力率ではなく、訂正の参考値です。")
        counterView = TextView(this).apply { textSize = 15f; box.addView(this) }
        refreshCounters()
        btn("計測を更新") { refreshCounters() }
        note("指定文テストは入力結果をその場で照合し、挿入・削除・置換による文字誤り率（CER）を測ります。文章は保存しません。普段の入力指標とは別です。")
        btn("日本語の入力精度を測定") { practice("ja", "今日は天気がいいので、駅まで歩いて行きます。") }
        btn("英語の入力精度を測定") { practice("en", "Yes cuz I'd like to meet you tomorrow morning.") }
        btn("計測データを消す") { ask("入力の計測データを消しますか？") { prefs.clearCounters(); refreshCounters() } }

        head("先読み（次の言葉の予測）")
        box.addView(RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL
            listOf("なし", "小", "中", "大").forEachIndexed { i, n -> addView(RadioButton(context).apply { text = n; id = 200 + i; textSize = 16f; minHeight = (48 * dp).toInt() }, RadioGroup.LayoutParams(0, -2, 1f)) }
            check(200 + prefs.ahead); setOnCheckedChangeListener { _, id -> prefs.ahead = id - 200 }
        })
        note("小：確定した後に、次の1語を出します。\n中：続きの言い回し（例：今日は→朝から雨）も混ぜ、書きかけの文を開いたときにも出します。\n大：言い回しを増やし、打っている途中や、何も書いていないときにも出します。")

        head("自分に合わせた予測")
        sw("自分の言い回しを覚えて、続きを先に出す", prefs.habits) { prefs.habits = it }
        sw("コピーした文の言葉を候補に出す（10分間）", prefs.copyWords) { prefs.copyWords = it }
        note("2回以上書いた言い回しを、次から先に出します。端末の中だけに置き、シークレット中・パスワード欄・4けた以上の数字・メールアドレスは覚えません。下の「全部消す」で一緒に消えます。")

        head("変換の学習")
        btn("変換と予測の学習を全部消す") { ask("覚えた言葉と選び方を全部消しますか？元に戻せません。") { prefs.enWords = "";  prefs.wipeMozc = prefs.wipeMozc + 1; if (Mozc.ready) { Mozc.eval("clear"); Mozc.eval("sync"); prefs.wipeDone = prefs.wipeMozc } } }
        note("パスワード欄と、アプリが学習を断っている欄では学習しません。通信する権限が無いので、入力した内容が外に送られることはありません。")

        head("コピーの履歴")
        note("コピーした文字と画像を、新しい順に${Clips.MAX_ITEMS}個（画像は${Clips.MAX_IMAGES}枚）まで残します。キーボードの上の貼り付けボタンから使えます。")
        sw("コピーの履歴を残す", prefs.clips) { prefs.clips = it }
        shots = sw("スクリーンショットも履歴に入れる", prefs.shots && Clips.allowed(this)) { on ->
            prefs.shots = on
            if (on) { prefs.lastShot = maxOf(prefs.lastShot, System.currentTimeMillis() / 1000 - 86400); if (!Clips.allowed(this)) requestPermissions(arrayOf(Clips.permission), 1) }
        }
        note("オンにする前の1日分と、その後に撮ったスクリーンショットが入ります。写真を見る許可が必要です（「すべて許可」を選びます。「選択した写真」では入りません）。見るのはスクリーンショットのフォルダだけです。")
        btn("コピーの履歴を全部消す") { ask("コピーの履歴を全部消しますか？") { Clips.get(this).clear() } }

        if (intent.getBooleanExtra("shots", false)) shots?.let { it.isChecked = true }

        head("使っているもの")
        note("版：" + packageManager.getPackageInfo(packageName, 0).versionName + "（更新は別アプリ「指キーボードの更新」で行います）")
        btn("ライセンスを見る") { AlertDialog.Builder(this).setMessage(assets.open("licenses.txt").bufferedReader().readText()).setPositiveButton("閉じる", null).show() }
    }
    private var counterView: TextView? = null
    private fun refreshCounters() {
        val hands = listOf("both" to "両手", "right" to "右手", "left" to "左手")
        val kinds = listOf("kana" to "かなフリック", "romaji" to "ローマ字", "english" to "英語")
        counterView?.text = buildString {
            append(prefs.counters().summary())
            append("\n\n指定文の測定\n日本語：").append(prefs.practice("ja").summary())
            append("\n英語：").append(prefs.practice("en").summary())
            for ((h, title) in hands) {
                val f = FlickProfile(prefs.flick(h))
                val c = prefs.contextTuner(h)
                append("\n\n$title：方向の学習 ${f.sampleCount()}件")
                append("\n方向：${f.tuner.label}（${f.tuner.observed}/${DecisionTuner.WINDOW}件）")
                append("　文脈：${c.label}（${c.observed}/${DecisionTuner.WINDOW}件）")
                for ((k, name) in kinds) {
                    val count = prefs.counters("$h.$k")
                    if (count != InputCounters()) {
                        append("\n$name：${count.keys}キー、削除${count.deletes}、候補${count.candidates}")
                        if (k == "kana") append("、方向補正${count.adjusted}（削除${count.flickRejected}）")
                        if (k == "english") append("、文脈補正${count.contextFixes}（取消${count.contextUndo}）")
                    }
                }
            }
        }
    }

    private fun practice(lang: String, reference: String) {
        val pad = (16 * dp).toInt()
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0) }
        content.addView(TextView(this).apply { text = reference; textSize = 18f; setTextIsSelectable(false) })
        val entry = EditText(this).apply {
            hint = "上の文章をコピーせず入力"; minLines = 2; isSaveEnabled = false
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(android.text.InputFilter.LengthFilter(PracticeScore.MAX_LENGTH))
        }
        content.addView(entry)
        AlertDialog.Builder(this).setTitle("入力精度テスト").setView(content)
            .setNegativeButton("閉じる", null).setPositiveButton("結果を見る") { _, _ ->
                val result = PracticeScore.measure(reference, entry.text.toString())
                entry.text.clear()
                if (result != null) {
                    prefs.addPractice(lang, result)
                    refreshCounters()
                    AlertDialog.Builder(this).setTitle("入力結果")
                        .setMessage(result.summary() + if (!prefs.inputStats || prefs.quiet) "\n計測停止中のため保存しません。" else "\n文字数と誤り数だけを保存しました。")
                        .setPositiveButton("閉じる", null).show()
                }
            }.show()
    }
    override fun onResume() { super.onResume(); refreshCounters() }
    private var shots: Switch? = null
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        if (!Clips.allowed(this)) { shots?.isChecked = false; Toast.makeText(this, "許可がないため、オフにしました", Toast.LENGTH_SHORT).show() }
    }
    private fun head(s: String) = box.addView(TextView(this).apply { text = s; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, (26 * dp).toInt(), 0, (6 * dp).toInt()) })
    private fun bar(lo: Int, hi: Int, v: Int, f: (Int) -> Unit) = box.addView(SeekBar(this).apply { min = lo; max = hi; progress = v; setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { if (u) f(v) }
        override fun onStartTrackingTouch(s: SeekBar) {}
        override fun onStopTrackingTouch(s: SeekBar) {}
    }) }, LinearLayout.LayoutParams(-1, (44 * dp).toInt()))
    private fun note(s: String) = box.addView(TextView(this).apply { text = s; textSize = 14f; setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt()) })
    private fun btn(s: String, f: () -> Unit) = box.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } })
    @Suppress("DEPRECATION")
    private fun sw(s: String, v: Boolean, f: (Boolean) -> Unit) = Switch(this).apply { text = s; isChecked = v; textSize = 16f; minHeight = (52 * dp).toInt(); setOnCheckedChangeListener { _: View, on -> f(on) }; box.addView(this, LinearLayout.LayoutParams(-1, -2)) }
    private fun ask(s: String, f: () -> Unit) = AlertDialog.Builder(this).setMessage(s).setPositiveButton("消す") { _, _ -> f(); Toast.makeText(this, "消しました", Toast.LENGTH_SHORT).show() }.setNegativeButton("やめる", null).show()
}
