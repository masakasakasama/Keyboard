package app.mozckbd

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var box: LinearLayout            // 今、部品を足している場所
    private lateinit var body: LinearLayout
    private lateinit var pal: Palette
    private val dp get() = resources.displayMetrics.density
    private val page get() = intent.getStringExtra("page") ?: "home"
    private val manager by lazy { getSystemService(InputMethodManager::class.java) }
    private fun enabled() = manager.enabledInputMethodList.any { it.packageName == packageName }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = Prefs(this); pal = Palette(this)
        actionBar?.hide()
        val pad = (16 * dp).toInt()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, pad * 3); isFocusableInTouchMode = true }
        setContentView(ScrollView(this).apply { addView(body); fitsSystemWindows = true; setBackgroundColor(pal.bg); isVerticalScrollBarEnabled = false })
        if (page != "home") build()
        body.requestFocus()  // 開いただけでキーボードが出ないようにする
    }
    override fun onResume() { super.onResume(); if (page == "home") build() else refreshCounters() }  // 戻ってきたら、今の値に直す

    private fun build() {
        body.removeAllViews(); box = body
        title = PAGES[page] ?: getString(R.string.app_name)
        body.addView(TextView(this).apply {
            text = if (page == "home") title else "‹  $title"; textSize = if (page == "home") 28f else 22f; setTextColor(pal.ink)
            setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL; minHeight = (64 * dp).toInt(); tag = "title"
            if (page != "home") { contentDescription = "戻る"; setOnClickListener { finish() } }
        }, LinearLayout.LayoutParams(-1, -2))
        when (page) {
            "touch" -> touch(); "convert" -> convert(); "layout" -> layouts(); "look" -> look()
            "learn" -> learn(); "stats" -> stats(); "copy" -> copy(); "words" -> words(); "manage" -> manage(); else -> home()
        }
    }

    private fun onOff(b: Boolean) = if (b) "オン" else "オフ"
    private fun level(v: Int) = if (v == 0) "オフ" else "$v"

    /** 最初の画面。種類と、今の値だけを出す */
    private fun home() {
        if (!enabled()) card("使い始める") {
            btn("1. キーボードを有効にする") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            btn("2. このキーボードに切り替える") { manager.showInputMethodPicker() }
        }
        card {
            go("touch", "フリック感度 ${prefs.flickSensitivity}・押し間違い補正 ${level(prefs.keyPower)}")
            go("convert", "予測変換 ${level(prefs.ahead)}・候補 ${if (prefs.twoRows) 2 else 1}段・英語とドイツ語の自動修正 ${onOff(prefs.enFix)}")
            go("layout", "日本語 ${if (prefs.qwertyJa) "ローマ字" else "フリック"}・英語 QWERTY")
            go("words", "${prefs.words.size}語を登録")
            go("look", "高さ ${prefs.height}・横幅 ${prefs.wide}%・${HANDS[prefs.hand]}・振動 ${onOff(prefs.haptic)}")
        }
        card {
            go("learn", "言い回し ${onOff(prefs.habits)}・指のくせ ${onOff(prefs.personal)}・計測 ${onOff(prefs.inputStats)}")
            go("copy", "コピーの履歴 ${onOff(prefs.clips)}・シークレット ${onOff(prefs.quiet)}")
            go("manage", "版 ${version()}・学習の消去・ライセンス")
        }
    }

    private fun touch() {
        trial("ここで打って試せます")
        card {
            levelBar("flickSensitivity", "フリック感度", 1, prefs.flickSensitivity, "鈍い", "5＝これまで", "敏感", {
                "指を約%.1fミリ動かすと、フリックになります。".format(InputLevels.flickDp(it) * 25.4 / 160) +
                    if (it > 5) "短い動きで入りますが、「あ」のつもりが「い」になることが増えます。" else if (it < 5) "「あ」が打ちやすくなりますが、大きめに動かす必要があります。" else ""
            }) { prefs.flickSensitivity = it }
        }
        card {
            levelBar("keyPower", "押し間違い補正", 0, prefs.keyPower, "オフ", "5＝前の「大」", "強い", {
                when { it == 0 -> "次の文字の予想を使わず、押した場所だけで決めます。"
                    it <= 5 -> "キーの境目を押したとき、次に来やすい文字のほうにします。"
                    else -> "境目から少し離れていても、次に来やすい文字のほうにします。珍しい言葉は打ちにくくなることがあります。" }
            }) { prefs.keyPower = it }
            note("キーの見た目は変わりません。")
        }
    }

    private fun convert() {
        trial("ここで打って試せます")
        card {
            levelBar("ahead", "予測変換の強さ", 0, prefs.ahead, "オフ", "おすすめは10", "強い", {
                when { it == 0 -> "次の言葉を出しません。打っている言葉の候補は出ます。"
                    it <= 3 -> "辞書が中心。" + if (it == 1) "次の言葉は3つまで。打ち間違いは直しません。" else if (it == 2) "打ち間違いは直しません。" else "打ち間違いは、はっきりしたものだけ直し案を出します。"
                    it <= 5 -> "辞書に加えて、打ち間違いの直し案と、よく書く続きを出します。"
                    it <= 8 -> if (it == 6) "打ち間違いの直し案を増やし、よく書く続きを、打っている途中でも先に出します。" else "打ち間違いの直し案をさらに増やし、1回書いた続きも、打っている途中で先に出します。"
                    it == 9 -> "8までに加えて、日本語の候補を、前の文章に合う順に並べます。"
                    else -> "9に加えて、候補を広く探します。" } + example(it)
            }) { prefs.ahead = it }
            note("強くしても、長い文を勝手に作ることはありません。")
        }
        card("候補の段数") {
            choice(listOf("rows1" to "1段", "rows2" to "2段（一度に見える候補が増えます）"), if (prefs.twoRows) "rows2" else "rows1") { prefs.twoRows = it == "rows2" }
            note("字とキーの大きさは変わりません。2段にすると、キーボードが少し高くなります。横向きでは1段です。")
        }
        card("絵文字") { 
            box.addView(TextView(this).apply { text = "言葉に合う絵文字を候補に出す（ありがとう → 🙏、birthday → 🎂）"; textSize = 14f; setTextColor(pal.sub) })
            choice(listOf("emoji0" to "出さない", "emoji1" to "少なめ：あいさつなど決まった言葉だけ、後ろのほうに1つ", "emoji2" to "ふつう：3番目あたりに3つまで", "emoji3" to "多め：2番目から6つまで"), "emoji${prefs.emojiLevel}") { prefs.emojiLevel = it.last().digitToInt() }
        }
        card("日本語") {
            sw("「確定」で漢字にする", prefs.enterKanji, "4文字以上のとき、自然な変換で確定します。3文字以下と、変換を取り消した直後は、打ったままです。") { prefs.enterKanji = it }
        }
        card("英語とドイツ語") {
            sw("打ち間違いを自動で直す", prefs.enFix, "teh → the、dont → don't など。") { prefs.enFix = it }
            sw("次の言葉を見て直す", prefs.contextFix, "後に続く2語までを見て、前の言葉を直します。直したところは赤く出て、↩ で戻せます。") { prefs.contextFix = it }
        }
    }
    /** 実際のエンジンの答えと、この端末でかかった時間 */
    private fun example(level: Int): String {
        if (level == 0) return ""
        if (!Mozc.ready) return "\n\n例は、上の欄で一度キーボードを開くと出ます。"
        Mozc.eval("cancel"); Mozc.eval("level", "$level"); Mozc.eval("fix", "1"); Mozc.eval("context", "服を")
        val t = android.os.SystemClock.elapsedRealtimeNanos(); val a = Mozc.eval("type", "きる")?.cands ?: emptyList(); val ms = (android.os.SystemClock.elapsedRealtimeNanos() - t) / 1e6
        Mozc.eval("context", "髪を"); val b = Mozc.eval("type", "きる")?.cands ?: emptyList(); Mozc.eval("cancel"); Mozc.eval("level", "${prefs.ahead}")
        return "\n\n例「服を」の後に「きる」：${a.take(4).joinToString("、")}\n例「髪を」の後に「きる」：${b.take(4).joinToString("、")}\nこの端末でかかった時間：${if (ms < 1) "1ミリ秒未満" else "%.0fミリ秒".format(ms)}"
    }

    private fun layouts() {
        card("日本語の打ち方") {
            choice(listOf("kana" to "フリック（かな）", "romaji" to "ローマ字（QWERTY）"), if (prefs.qwertyJa) "romaji" else "kana") { prefs.qwertyJa = it == "romaji" }
            note("キーボードを開き直すと変わります。")
        }
        card("英語") { note("QWERTY配列です。ドイツ語は QWERTZ配列で、ä ö ü ß のキーがあります。")
            note("地球のキーを長押しすると、日本語・English・Deutsch を選べます。短く押すと、日本語と、最後に選んだ英語かドイツ語を行き来します。") }
        card("言語の切り替え") { note("左下の地球の印のキーで切り替えます。どの画面でも同じ場所です。最後に使った言語で始まります。") }
        trial("ここで打って試せます")
    }

    /** 単語の登録 */
    private fun words() {
        fun entry(h: String, t: String) = EditText(this).apply { hint = h; tag = t; isSingleLine = true; textSize = 17f; setTextColor(pal.ink); setHintTextColor(pal.sub) }
        card("単語を登録する") {
            val yomi = entry("よみ（例：めあど）", "yomi"); val word = entry("言葉（例：住所や名前、決まった文）", "word")
            box.addView(yomi, LinearLayout.LayoutParams(-1, -2)); box.addView(word, LinearLayout.LayoutParams(-1, -2))
            btn("登録する") {
                val y = yomi.text.toString().trim().map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString(""); val w = word.text.toString().trim().replace('\t', ' ')
                val p = (y to w)
                if (y.isEmpty() || w.isEmpty()) Toast.makeText(this, "よみと言葉の両方を入れてください", Toast.LENGTH_SHORT).show()
                else if (y.any { it !in 'ぁ'..'ゖ' && it != 'ー' && it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }) Toast.makeText(this, "よみは、ひらがなか英字で入れてください", Toast.LENGTH_LONG).show()
                else { prefs.words = listOf(p) + prefs.words.filter { it != p }.take(999); build(); Toast.makeText(this, "登録しました", Toast.LENGTH_SHORT).show() }
            }
            note("よみを打つと候補に出ます。英字のよみは、英語のキーボードで出ます。この端末の中だけに置きます。")
        }
        val all = prefs.words
        if (all.isNotEmpty()) card("登録した単語（${all.size}）") {
            for (p in all) box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = (56 * dp).toInt()
                addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { text = p.second; textSize = 16f; setTextColor(pal.ink) }); addView(TextView(context).apply { text = p.first; textSize = 13f; setTextColor(pal.sub) }) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply { text = "消す"; textSize = 15f; setTextColor(pal.accent); val q = (12 * dp).toInt(); setPadding(q, q, q, q); setOnClickListener { ask("「${p.second.take(20)}」を消しますか？") { prefs.words = prefs.words.filter { it != p }; build() } } })
            })
        }
    }

    private fun look() {
        card("大きさ") {
            slider("height", "キーの高さ", 44, 70, prefs.height, { "$it" }, "低い", "", "高い") { prefs.height = it }
            slider("wide", "横幅", 60, 100, prefs.wide, { "$it%" }, "狭い", "", "広い") { prefs.wide = it }
            sw("上に数字の段を出す", prefs.numRow, "日本語でも英語でも、123 を押さずに数字を打てます。横向きでは出しません。") { prefs.numRow = it }
            note("キーボードを開き直すと変わります。")
        }
        card("使う手") { choice(HANDS.toList(), prefs.hand) { prefs.hand = it }; note("片手にすると、その側に寄せます。") }
        card { sw("キーの振動", prefs.haptic) { prefs.haptic = it } }
        trial("ここを押すとキーボードが開きます")
    }

    private fun learn() {
        card("覚えること") {
            sw("よく使う言い回し", prefs.habits, "2回以上書いた続きを、先に候補に出します。") { prefs.habits = it }
            sw("指が押す場所のくせ", prefs.personal, "ずれて押しても、狙ったキーになるようにします。") { prefs.personal = it }
            sw("フリックの向きのくせ", prefs.flickAdaptive, "斜めになりやすい向きを合わせます。") { prefs.flickAdaptive = it }
            sw("直しすぎたら自動で弱める", prefs.autoTune, "補正24回ごとに、消したり戻したりした数を見て調整します。") { prefs.autoTune = it }
            note("覚えたことは端末の中だけに置きます。パスワード欄・シークレット中・学習を断る欄では覚えません。指のくせは、両手・左手・右手で分けて覚えます。")
        }
        card { go("stats", "指定した文で測る・これまでの件数") }
    }

    private fun stats() {
        card("指定した文を打って測る") {
            note("打ち間違いの割合を出します。文章は保存しません。")
            btn("日本語で測る") { practice("ja", "今日は天気がいいので、駅まで歩いて行きます。") }
            btn("英語で測る") { practice("en", "Yes cuz I'd like to meet you tomorrow morning.") }
            btn("ドイツ語で測る") { practice("de", "Ich möchte morgen mit dir zum Bahnhof gehen.") }
        }
        card("ふだんの記録") {
            sw("件数を記録する", prefs.inputStats, "打鍵・削除・候補の表示と選択・処理時間の集計だけです。打った内容や使ったアプリは記録しません。") { prefs.inputStats = it; refreshCounters() }
            counterView = TextView(this).apply { textSize = 14f; setTextColor(pal.ink); setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt()); box.addView(this) }
            note("消した割合は、打ち間違いの割合そのものではありません。")
            btn("計測データを消す") { ask("入力の計測データを消しますか？") { prefs.clearCounters(); refreshCounters() } }
        }
        refreshCounters()
    }

    private fun copy() {
        card("コピーの履歴") {
            sw("コピーの履歴を残す", prefs.clips, "文字と画像を3時間、新しい順に${Clips.MAX_ITEMS}個（画像は${Clips.MAX_IMAGES}枚）まで残します。") { prefs.clips = it }
            shots = sw("スクリーンショットも入れる", prefs.shots && Clips.allowed(this), "直近3時間分と、その後の分が入ります。写真の許可は「すべて許可」を選んでください。見るのはスクリーンショットのフォルダだけです。") { on ->
                prefs.shots = on
                if (on) { prefs.lastShot = maxOf(prefs.lastShot, System.currentTimeMillis() / 1000 - Clips.RETENTION_MILLIS / 1000); if (!Clips.allowed(this)) requestPermissions(arrayOf(Clips.permission), 1) }
            }
            sw("セキュアフォルダのものを残さない", prefs.mainOnly, "通常の画面でコピー・撮影したと確かめられたものだけを残します。「使用状況へのアクセス」の許可が要り、許可がない間は何も残しません。") { on ->
                prefs.mainOnly = on
                if (on && !MainSide.allowed(this)) startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            sw("コピーした文の言葉を候補に出す", prefs.copyWords, "コピーしてから10分間、打ち始めが合えば出します。") { prefs.copyWords = it }
            btn("コピーの履歴を全部消す") { ask("コピーの履歴を全部消しますか？") { Clips.get(this).clear() } }
        }
        card("プライバシー") {
            note("シークレットは、キーボードの上の帽子とメガネの印で切り替えます（今は${onOff(prefs.quiet)}）。その間は、打った言葉・コピー・スクリーンショットを残しません。")
            note("キーボードは通信の権限を持っていません。打った内容を外に送ることはできません。")
        }
        if (intent.getBooleanExtra("shots", false)) { intent.removeExtra("shots"); shots?.isChecked = true }
    }

    private fun manage() {
        card("学習の消去") {
            btn("覚えた言葉と言い回しを全部消す") { ask("覚えた言葉と選び方を全部消しますか？元に戻せません。", done = "次にキーボードを開いたときに消えます") { prefs.forgetWords(); prefs.wipeMozc = prefs.wipeMozc + 1 } }
            for ((id, n) in HANDS) btn("指のくせを消す（$n）") { ask("$n の指のくせを消しますか？") { prefs.clearTouch(id) } }
            btn("自動で変えた強さを元に戻す") { ask("補正の強さを初期状態に戻しますか？", "戻す", "戻しました") { prefs.resetTuning() } }
            note("言葉と言い回しは、次にキーボードを開いたときに消えます。")
        }
        card("キーボード") {
            btn("有効にする・停止する") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            btn("このキーボードに切り替える") { manager.showInputMethodPicker() }
        }
        card("このアプリ") {
            note("版：${version()}\n新しい版は、別アプリ「Fude 更新」で入れます。")
            btn("版ごとの変更を見る") { AlertDialog.Builder(this).setMessage(assets.open("changes.txt").bufferedReader().readText()).setPositiveButton("閉じる", null).show() }
            btn("ライセンスを見る") { AlertDialog.Builder(this).setMessage(assets.open("licenses.txt").bufferedReader().readText()).setPositiveButton("閉じる", null).show() }
        }
    }
    private fun version() = packageManager.getPackageInfo(packageName, 0).versionName

    // ---- 部品 ----
    private fun round(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = 18 * dp }
    /** 角の丸い囲み。title があれば上に見出しを出す */
    private fun card(title: String? = null, f: () -> Unit) {
        if (title != null) body.addView(TextView(this).apply { text = title; textSize = 14f; setTextColor(pal.accent); setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding((8 * dp).toInt(), (10 * dp).toInt(), 0, (6 * dp).toInt()) })
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(pal.key); setPadding((16 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt(), (6 * dp).toInt()) }
        body.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (14 * dp).toInt() }); box = c; f(); box = body
    }
    /** 次の画面への行。名前の下に今の値を出す */
    private fun go(to: String, now: String) = box.addView(LinearLayout(this).apply {
        tag = "go-$to"; gravity = Gravity.CENTER_VERTICAL; minimumHeight = (68 * dp).toInt(); isClickable = true; isFocusable = true
        setOnClickListener { startActivity(Intent(this@SettingsActivity, SettingsActivity::class.java).putExtra("page", to)) }
        addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = PAGES[to]; textSize = 17f; setTextColor(pal.ink) })
            addView(TextView(context).apply { text = now; textSize = 13f; setTextColor(pal.sub) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { text = "›"; textSize = 24f; setTextColor(pal.sub) })
    }, LinearLayout.LayoutParams(-1, -2))
    private fun trial(s: String) = body.addView(EditText(this).apply {
        hint = s; id = R.id.trial; minLines = 1; textSize = 17f; setTextColor(pal.ink); setHintTextColor(pal.sub); background = round(pal.key).apply { setStroke((1.5f * dp).toInt(), pal.accent) }
        val p = (14 * dp).toInt(); setPadding(p, p, p, p)
    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (14 * dp).toInt() })
    private fun choice(list: List<Pair<String, String>>, now: String, f: (String) -> Unit) = box.addView(RadioGroup(this).apply {
        for ((id, n) in list) addView(RadioButton(context).apply { this.id = View.generateViewId(); tag = "pick-$id"; text = n; textSize = 16f; setTextColor(pal.ink); minHeight = (48 * dp).toInt(); isChecked = id == now; setOnClickListener { f(id) } }, RadioGroup.LayoutParams(-1, -2))
    })
    private var counterView: TextView? = null
    private fun refreshCounters() {
        val hands = listOf("both" to "両手", "right" to "右手", "left" to "左手")
        val kinds = listOf("kana" to "かなフリック", "romaji" to "ローマ字", "english" to "英語", "german" to "ドイツ語")
        counterView?.text = buildString {
            append(prefs.counters().summary())
            append("\n\n指を離してから文字が出るまで")
            for ((l, n) in listOf("ja" to "日本語", "en" to "英語", "de" to "ドイツ語")) prefs.lag(l).let { a -> append("\n$n：").append(if (a[0] == 0L) "まだ記録がありません" else "平均 %.1fミリ秒　17以上 %.1f%%　50以上 %.1f%%　最大 ${a[4]}（${a[0]}回）".format(a[1].toDouble() / a[0], 100.0 * a[2] / a[0], 100.0 * a[3] / a[0])) }
            append("\n\n指定文の測定\n日本語：").append(prefs.practice("ja").summary())
            append("\n英語：").append(prefs.practice("en").summary())
            append("\nドイツ語：").append(prefs.practice("de").summary())
            append("\n\nバージョン別の利用状況（選択率は変換精度ではありません）")
            for (version in prefs.qualityVersions.take(3)) {
                append("\n0.1.").append(version)
                for ((lang, name) in listOf("ja" to "日本語", "en" to "英語", "de" to "ドイツ語")) {
                    val q = prefs.quality(version, lang)
                    if (q != TypingQuality()) append("\n").append(name).append("：").append(q.summary())
                }
            }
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
    private var shots: Switch? = null
    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        if (!Clips.allowed(this)) { shots?.isChecked = false; Toast.makeText(this, "許可がないため、オフにしました", Toast.LENGTH_SHORT).show() }
    }
    private fun slider(id: String, name: String, min: Int, max: Int, value: Int, describe: (Int) -> String,
                       low: String, middle: String, high: String, f: (Int) -> Unit) {
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            box.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        val row = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        val nameView = TextView(this).apply { text = name; textSize = 17f; setTextColor(pal.ink); setTypeface(typeface, android.graphics.Typeface.BOLD) }
        val valueView = TextView(this).apply {
            text = describe(value); textSize = 16f; tag = "$id-value"
            setTextColor(pal.accent); setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        row.addView(nameView, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(valueView, LinearLayout.LayoutParams(-2, -2))
        group.addView(row)
        group.addView(SeekBar(this).apply {
            tag = id; contentDescription = name
            this.min = min; this.max = max; progress = value
            if (max == 10) tickMark = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(pal.sub)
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
                setTextColor(pal.sub)
                gravity = when (i) { 0 -> android.view.Gravity.START; 1 -> android.view.Gravity.CENTER; else -> android.view.Gravity.END }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    /** 強さのつまみ。すぐ下に、その値で何が起きるかを出す */
    private fun levelBar(id: String, name: String, min: Int, value: Int, low: String, middle: String, high: String, effect: (Int) -> String, f: (Int) -> Unit) {
        val out = TextView(this).apply { textSize = 14f; setTextColor(pal.sub); tag = "$id-effect"; setPadding(0, 0, 0, (8 * dp).toInt()); minLines = 2; text = effect(value) }
        slider(id, name, min, 10, value, { if (it == 0) "オフ" else "$it / 10" }, low, middle, high) { f(it); out.text = effect(it) }
        box.addView(out)
    }
    private fun note(s: String) = box.addView(TextView(this).apply { text = s; textSize = 13f; setTextColor(pal.sub); setPadding(0, (6 * dp).toInt(), 0, (8 * dp).toInt()) })
    private fun btn(s: String, f: () -> Unit) = box.addView(TextView(this).apply { text = s; textSize = 16f; setTextColor(pal.accent); gravity = Gravity.CENTER_VERTICAL; minHeight = (50 * dp).toInt(); isClickable = true; isFocusable = true; setOnClickListener { f() } }, LinearLayout.LayoutParams(-1, -2))
    @Suppress("DEPRECATION")
    private fun sw(s: String, v: Boolean, about: String = "", f: (Boolean) -> Unit): Switch {
        val w = Switch(this).apply { text = s; isChecked = v; textSize = 16f; setTextColor(pal.ink); minHeight = (50 * dp).toInt(); setOnCheckedChangeListener { _: View, on -> f(on) } }
        box.addView(w, LinearLayout.LayoutParams(-1, -2))
        if (about.isNotEmpty()) box.addView(TextView(this).apply { text = about; textSize = 13f; setTextColor(pal.sub); setPadding(0, 0, (56 * dp).toInt(), (10 * dp).toInt()) })
        return w
    }
    private fun ask(s: String, yes: String = "消す", done: String = "消しました", f: () -> Unit) = AlertDialog.Builder(this).setMessage(s).setPositiveButton(yes) { _, _ -> f(); Toast.makeText(this, done, Toast.LENGTH_SHORT).show() }.setNegativeButton("やめる", null).show()

    companion object {
        private val PAGES = mapOf("touch" to "入力の感度", "convert" to "変換・予測", "layout" to "言語と配列", "words" to "単語の登録", "look" to "見た目・操作", "learn" to "学習・精度", "stats" to "入力の正確さを測る", "copy" to "コピー・プライバシー", "manage" to "管理・リセット")
        private val HANDS = linkedMapOf("both" to "両手", "left" to "左手", "right" to "右手")
    }
}
