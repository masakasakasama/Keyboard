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

        box.isFocusableInTouchMode = true
        box.requestFocus()
        val manager = getSystemService(InputMethodManager::class.java)
        val enabled = manager.enabledInputMethodList.any { it.packageName == packageName }
        if (!enabled) {
            head("使い始める")
            btn("キーボードを有効にする") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            btn("このキーボードに切り替える") { manager.showInputMethodPicker() }
        }

        head("入力の調整")
        levelBar("flickSensitivity", "フリック感度", 1, prefs.flickSensitivity, { "$it / 10" },
            "低い", "5・従来", "高い", "短い動きで反応させたいときは上げる。") { prefs.flickSensitivity = it }
        levelBar("keyPower", "キー予測", 0, prefs.keyPower, { if (it == 0) "オフ" else "$it / 10" },
            "オフ", "5・旧 大", "強い", "次に来やすいキーを押しやすくする。") { prefs.keyPower = it }
        levelBar("ahead", "先読み", 0, prefs.ahead, { if (it == 0) "オフ" else "$it / 10" },
            "オフ", "5・旧 大", "強い", "高いほど長い言い回しや入力途中の予測を増やす。") { prefs.ahead = it }
        note("旧設定の小＝2、中＝3、大＝5。6〜10はこれまでより強くなります。")
        box.addView(EditText(this).apply { hint = "ここで設定を試せます"; id = R.id.trial; minLines = 2 })

        head("キーボードの表示")
        slider("height", "キーの高さ", 44, 70, prefs.height, { "${it} dp" }, "低い", "", "高い") { prefs.height = it }
        slider("wide", "横幅", 60, 100, prefs.wide, { "${it}%" }, "狭い", "", "広い") { prefs.wide = it }
        sw("ローマ字入力（QWERTY）", prefs.qwertyJa) { prefs.qwertyJa = it }
        sw("キーの振動", prefs.haptic) { prefs.haptic = it }
        note("高さ・横幅・配列はキーボードを開き直すと反映されます。")

        head("自動補正と個人学習")
        sw("英語のスペル・タイポ補正", prefs.enFix) { prefs.enFix = it }
        sw("英語の文脈による再補正", prefs.contextFix) { prefs.contextFix = it }
        note("後続の最大2語で見直し、変更箇所は赤色で表示。↩で元に戻せます。")
        sw("タッチ位置の個人学習", prefs.personal) { prefs.personal = it }
        sw("フリック方向の個人学習", prefs.flickAdaptive) { prefs.flickAdaptive = it }
        note("キーボードの表示位置（左右・両手）ごとに学習します。実際に使っている手の自動識別はしません。")
        sw("補正の強さを自動調整", prefs.autoTune) { prefs.autoTune = it; refreshCounters() }
        note("補正24件ごとに取消・削除を評価し、強さを調整。")
        sw("よく使う言い回しを覚える", prefs.habits) { prefs.habits = it }
        sw("コピーした言葉を候補に出す", prefs.copyWords) { prefs.copyWords = it }
        note("学習は端末内だけ。パスワード・シークレット・学習禁止の欄は対象外です。")

        head("入力精度の計測")
        sw("入力の計測を記録", prefs.inputStats) { prefs.inputStats = it; refreshCounters() }
        note("入力内容や入力先は記録しません。削除率は誤入力率ではなく、訂正の参考値です。")
        counterView = TextView(this).apply { textSize = 15f; box.addView(this) }
        refreshCounters()
        btn("計測を更新") { refreshCounters() }
        note("指定文テストで入力結果の文字誤り率（CER）を測ります。文章は保存しません。")
        btn("日本語の入力精度を測定") { practice("ja", "今日は天気がいいので、駅まで歩いて行きます。") }
        btn("英語の入力精度を測定") { practice("en", "Yes cuz I'd like to meet you tomorrow morning.") }

        head("学習・計測のリセット")
        btn("自動調整を初期状態に戻す") { ask("補正の強さを初期状態に戻しますか？") { prefs.resetTuning(); refreshCounters() } }
        for ((id, n) in listOf("both" to "両手", "right" to "右手", "left" to "左手")) btn("指のずれの学習を消す（$n）") { ask("$n の指のずれの学習を消しますか？") { prefs.clearTouch(id); refreshCounters() } }
        btn("計測データを消す") { ask("入力の計測データを消しますか？") { prefs.clearCounters(); refreshCounters() } }
        btn("変換と予測の学習を全部消す") { ask("覚えた言葉と選び方を全部消しますか？元に戻せません。") { prefs.enWords = ""; prefs.wipeMozc = prefs.wipeMozc + 1; if (Mozc.ready) { Mozc.eval("clear"); Mozc.eval("sync"); prefs.wipeDone = prefs.wipeMozc } } }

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

        head("キーボードの管理")
        if (enabled) {
            btn("キーボードを有効にする・停止する") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            btn("このキーボードに切り替える") { manager.showInputMethodPicker() }
        }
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
    private fun slider(id: String, name: String, min: Int, max: Int, value: Int, describe: (Int) -> String,
                       low: String, middle: String, high: String, f: (Int) -> Unit) {
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            box.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        val row = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        val nameView = TextView(this).apply { text = name; textSize = 16f; setTypeface(typeface, android.graphics.Typeface.BOLD) }
        val valueView = TextView(this).apply {
            text = describe(value); textSize = 16f; tag = "$id-value"
            setTextColor(Palette(context).accent); setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        row.addView(nameView, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(valueView, LinearLayout.LayoutParams(-2, -2))
        group.addView(row)
        group.addView(SeekBar(this).apply {
            tag = id; contentDescription = name
            this.min = min; this.max = max; progress = value
            if (max == 10) tickMark = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Palette(context).sub)
                setSize((3 * dp).toInt(), (3 * dp).toInt())
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) {
                    valueView.text = describe(v)
                    if (u) f(v)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(-1, (44 * dp).toInt()))
        group.addView(LinearLayout(this).apply {
            for ((i, caption) in listOf(low, middle, high).withIndex()) addView(TextView(context).apply {
                text = caption; textSize = 12f
                setTextColor(Palette(context).sub)
                gravity = when (i) { 0 -> android.view.Gravity.START; 1 -> android.view.Gravity.CENTER; else -> android.view.Gravity.END }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    private fun levelBar(id: String, name: String, min: Int, value: Int, describe: (Int) -> String,
                         low: String, middle: String, high: String, description: String, f: (Int) -> Unit) {
        slider(id, name, min, 10, value, describe, low, middle, high, f)
        note(description)
    }
    private fun note(s: String) = box.addView(TextView(this).apply { text = s; textSize = 14f; setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt()) })
    private fun btn(s: String, f: () -> Unit) = box.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } })
    @Suppress("DEPRECATION")
    private fun sw(s: String, v: Boolean, f: (Boolean) -> Unit) = Switch(this).apply { text = s; isChecked = v; textSize = 16f; minHeight = (52 * dp).toInt(); setOnCheckedChangeListener { _: View, on -> f(on) }; box.addView(this, LinearLayout.LayoutParams(-1, -2)) }
    private fun ask(s: String, f: () -> Unit) = AlertDialog.Builder(this).setMessage(s).setPositiveButton("消す") { _, _ -> f(); Toast.makeText(this, "消しました", Toast.LENGTH_SHORT).show() }.setNegativeButton("やめる", null).show()
}
