package app.mozckbd

import android.content.Context

class Prefs(c: Context) : EnglishComposer.Store {
    val sp = c.getSharedPreferences("kbd", Context.MODE_PRIVATE)
    var hand: String get() = sp.getString("hand", "both")!!; set(v) = sp.edit().putString("hand", v).apply()
    var qwertyJa: Boolean get() = sp.getBoolean("qwertyJa", false); set(v) = sp.edit().putBoolean("qwertyJa", v).apply()
    var smartKeys: Boolean get() = sp.getBoolean("smartKeys", true); set(v) = sp.edit().putBoolean("smartKeys", v).apply()
    /** 次に来やすいキーを押しやすくする強さ。0 なし / 1〜10（5=従来の大） */
    var keyPower: Int get() = InputLevels.prediction(sp.getInt("keyPowerLevel", InputLevels.legacy(sp.getInt("keyPower", if (smartKeys) 2 else 0)))); set(v) = sp.edit().putInt("keyPowerLevel", InputLevels.prediction(v)).apply()
    /** 自分の言い回しを覚える / コピーした文の言葉を候補に出す */
    var habits: Boolean get() = sp.getBoolean("habits", true); set(v) = sp.edit().putBoolean("habits", v).apply()
    var copyWords: Boolean get() = sp.getBoolean("copyWords", true); set(v) = sp.edit().putBoolean("copyWords", v).apply()
    var purged: Boolean get() = sp.getBoolean("purged2", false); set(v) = sp.edit().putBoolean("purged2", v).apply()
    /** 確定キーで、漢字に変換してから確定する */
    var enterKanji: Boolean get() = sp.getBoolean("enterKanji", true); set(v) = sp.edit().putBoolean("enterKanji", v).apply()
    /** 言葉に合う絵文字を候補に出す量。0 出さない、1 少なめ、2 ふつう、3 多め */
    var emojiLevel: Int get() = sp.getInt("emojiLevel", 2); set(v) = sp.edit().putInt("emojiLevel", v).apply()
    /** 登録した単語。1行に「よみ TAB 言葉」 */
    var words: List<Pair<String, String>> get() = sp.getString("words", "")!!.lines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        set(v) = sp.edit().putString("words", v.joinToString("\n") { "${it.first}\t${it.second}" }).putInt("wordsGen", wordsGen + 1).apply()
    val wordsGen get() = sp.getInt("wordsGen", 0)
    /** 予測変換の強さ。0.1.77 で意味を変えたので、前の設定は「出さない」だけを引き継ぐ */
    var ahead: Int get() = InputLevels.prediction(sp.getInt("predictLevel", if (sp.getInt("aheadLevel", sp.getInt("ahead", 1)) == 0) 0 else InputLevels.DEFAULT_POWER)); set(v) = sp.edit().putInt("predictLevel", InputLevels.prediction(v)).apply()
    /** 候補を2段で出す */
    var twoRows: Boolean get() = sp.getBoolean("twoRows", true); set(v) = sp.edit().putBoolean("twoRows", v).apply()
    /** 1〜10。5は従来と同じ距離。 */
    var flickSensitivity: Int get() = InputLevels.flick(sp.getInt("flickSensitivity", InputLevels.DEFAULT_FLICK)); set(v) = sp.edit().putInt("flickSensitivity", InputLevels.flick(v)).apply()
    /** かなから数字を開いたとき、横並びにする（最後に使ったほう） */
    /** 文字のキーの上に、数字の段を出す */
    var numRow: Boolean get() = sp.getBoolean("numRow", true); set(v) = sp.edit().putBoolean("numRow", v).apply()
    /** キーを離してから処理が終わるまでの時間。回数, 合計ms, 17ms以上, 50ms以上, 最大ms */
    fun lag(lang: String) = sp.getString("lag.$lang", "")!!.split(',').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 5 }?.toLongArray() ?: LongArray(5)
    fun addLag(lang: String, a: LongArray) { if (!inputStats || a[0] == 0L) return; val b = lag(lang); for (i in 0..3) b[i] += a[i]; b[4] = maxOf(b[4], a[4]); sp.edit().putString("lag.$lang", b.joinToString(",")).apply() }
    var flatNum: Boolean get() = sp.getBoolean("flatNum", false); set(v) = sp.edit().putBoolean("flatNum", v).apply()
    /** キーボードの横幅（画面の何%か） */
    var wide: Int get() = sp.getInt("wide", 100); set(v) = sp.edit().putInt("wide", v).apply()
    var emojiRecent: List<String> get() = sp.getString("emoji", "")!!.split(' ').filter { it.isNotEmpty() }; set(v) = sp.edit().putString("emoji", v.joinToString(" ")).apply()
    /** 最後に使っていたのが英語なら true。次に開いたときも同じ言語で始める */
    var english: Boolean get() = sp.getBoolean("english", false); set(v) = sp.edit().putBoolean("english", v).apply()
    var personal: Boolean get() = sp.getBoolean("personal", true); set(v) = sp.edit().putBoolean("personal", v).apply()
    /** 文字や入力先を保存しない計測・方向学習・自動調整。設定で停止できる。 */
    var flickAdaptive: Boolean get() = sp.getBoolean("flickAdaptive", true); set(v) { sp.edit().putBoolean("flickAdaptive", v).apply() }
    var autoTune: Boolean get() = sp.getBoolean("autoTune", true); set(v) { sp.edit().putBoolean("autoTune", v).apply() }
    override var contextFix: Boolean get() = sp.getBoolean("contextFix", true); set(v) { sp.edit().putBoolean("contextFix", v).apply() }
    var inputStats: Boolean get() = sp.getBoolean("inputStats", true); set(v) { sp.edit().putBoolean("inputStats", v).putInt("statsGen", statsGen + 1).apply() }
    val statsGen get() = sp.getInt("statsGen", 0)
    private fun statKey(group: String, field: String) = if (group.isEmpty()) "stats.$field" else "stats.$group.$field"
    fun counters(group: String = "") = InputCounters.from { sp.getLong(statKey(group, InputCounters.fields[it]), 0) }
    fun addCounters(v: InputCounters, generation: Int, group: String = "") {
        if (!inputStats || generation != statsGen) return
        val e = sp.edit()
        for (g in listOf("", group).distinct()) {
            val all = (counters(g) + v).values()
            InputCounters.fields.forEachIndexed { i, field -> e.putLong(statKey(g, field), all[i]) }
        }
        e.apply()
    }
    fun clearCounters() = sp.edit().apply {
        sp.all.keys.filter { it.startsWith("stats.") || it.startsWith("practice.") || it.startsWith("quality.") }.forEach { remove(it) }
        remove("lag.ja"); remove("lag.en"); remove("lag.de"); putInt("statsGen", statsGen + 1)
    }.apply()
    /** 版ごと・言語ごとの件数だけ。文章や時刻、入力先は保持しない。 */
    val qualityVersions: List<Int> get() = sp.all.keys.mapNotNull { k ->
        if (k.startsWith("quality.")) k.split('.').getOrNull(1)?.toIntOrNull() else null
    }.distinct().sortedDescending()
    fun quality(version: Int, lang: String): TypingQuality =
        TypingQuality.parse(sp.getString("quality.$version.$lang", "")!!)
    fun addQuality(version: Int, lang: String, delta: TypingQuality, generation: Int) {
        if (!inputStats || quiet || generation != statsGen || lang !in listOf("ja", "en", "de")) return
        val e = sp.edit().putString("quality.$version.$lang", (quality(version, lang) + delta).save())
        val old = (qualityVersions + version).distinct().sortedDescending().drop(8).toSet()
        sp.all.keys.filter { it.startsWith("quality.") && it.split('.').getOrNull(1)?.toIntOrNull()?.let { v -> v in old } == true }.forEach { e.remove(it) }
        e.apply()
    }
    fun practice(lang: String) = PracticeScore(sp.getLong("practice.$lang.chars", 0), sp.getLong("practice.$lang.errors", 0), sp.getLong("practice.$lang.trials", 0))
    fun addPractice(lang: String, result: PracticeScore) {
        if (!inputStats || quiet) return
        val all = practice(lang) + result
        sp.edit().putLong("practice.$lang.chars", all.characters).putLong("practice.$lang.errors", all.errors).putLong("practice.$lang.trials", all.trials).apply()
    }
    fun contextTuner(hand: String = this.hand) = DecisionTuner(sp.getString("tune.context.$hand", "")!!)
    override val contextMargin get() = if (autoTune) contextTuner().contextMargin else 0.0
    fun observeContext(accepted: Boolean) {
        if (!autoTune || quiet) return
        val t = contextTuner(); t.observe(accepted); sp.edit().putString("tune.context.$hand", t.save()).apply()
    }
    fun resetTuning() = sp.edit().apply {
        sp.all.keys.filter { it.startsWith("tune.context.") }.forEach { remove(it) }
        // 方向の学習は維持したまま、調整履歴だけを初期状態にする。
        sp.all.keys.filter { it.startsWith("flick.") }.forEach { k -> putString(k, sp.getString(k, "")!!.substringBefore('|')) }
        putInt("touchGen", touchGen + 1)
    }.apply()
    fun flick(hand: String) = sp.getString("flick." + hand, "")!!
    fun saveFlick(hand: String, data: String) = sp.edit().putString("flick." + hand, data).apply()
    override var enFix: Boolean get() = sp.getBoolean("enFix", true); set(v) = sp.edit().putBoolean("enFix", v).apply()
    /** 打ち間違いの直しを断った、日本語の読み */
    var noFixJa: Set<String> get() = sp.getString("noFixJa", "")!!.split('\n').filter { it.isNotEmpty() }.toCollection(LinkedHashSet()); set(v) = sp.edit().putString("noFixJa", v.toList().takeLast(1000).joinToString("\n")).apply()
    /** 覚えた語。ドイツ語は別にしまう */
    override var enWords: String get() = sp.getString(if (English.german) "deWords" else "enWords", "")!!; set(v) = sp.edit().putString(if (English.german) "deWords" else "enWords", v).apply()
    /** 英語・ドイツ語で覚えた語から消す。消したら true */
    fun forgetLatin(w: String): Boolean = listOf("enWords", "deWords").count { k ->
        val a = sp.getString(k, "")!!.split('\n'); val b = a.filter { !it.substringBefore('\t').equals(w, true) }
        (a.size != b.size).also { if (it) sp.edit().putString(k, b.joinToString("\n")).apply() }
    } > 0
    fun forgetWords() = sp.edit().remove("enWords").remove("deWords").apply()
    /** 英字のキーボードがドイツ語か（最後に選んだほう） */
    var german: Boolean get() = sp.getBoolean("german", false); set(v) = sp.edit().putBoolean("german", v).apply()
    /** 「残さない」モード。学習もコピーの履歴も残さない。オフにした時点より前のスクショは、後からも拾わない */
    var quiet: Boolean get() = sp.getBoolean("quiet", false); set(v) { sp.edit().putBoolean("quiet", v).apply(); if (!v) { lastShot = System.currentTimeMillis() / 1000 ; lastClip = System.currentTimeMillis() } }
    /** コピーしたものの履歴を残す / スクリーンショットも拾う（写真を見る許可が要る） / 最後に拾った時刻（秒） */
    var clips: Boolean get() = sp.getBoolean("clips", true); set(v) = sp.edit().putBoolean("clips", v).apply()
    /** 通常の画面でコピーしたと確かめられたものだけを残す（セキュアフォルダのものを混ぜない） */
    var mainOnly: Boolean get() = sp.getBoolean("mainOnly", true); set(v) = sp.edit().putBoolean("mainOnly", v).apply()
    var shots: Boolean get() = sp.getBoolean("shots", false); set(v) = sp.edit().putBoolean("shots", v).apply()
    /** 最後に履歴へ入れたコピーの時刻 */
    var lastClip: Long get() = sp.getLong("lastClip", 0); set(v) = sp.edit().putLong("lastClip", v).apply()
    var lastShot: Long get() = sp.getLong("lastShot", 0); set(v) = sp.edit().putLong("lastShot", v).apply()
    var haptic: Boolean get() = sp.getBoolean("haptic", true); set(v) = sp.edit().putBoolean("haptic", v).apply()
    var height: Int get() = sp.getInt("height", 54); set(v) = sp.edit().putInt("height", v).apply()
    /** 設定画面で「消去」を押すと増える。キーボード側が気付いて学習を消す */
    var wipeMozc: Int get() = sp.getInt("wipeMozc", 0); set(v) = sp.edit().putInt("wipeMozc", v).apply()

    var wipeDone: Int get() = sp.getInt("wipeDone", 0); set(v) = sp.edit().putInt("wipeDone", v).apply()

    fun touch(hand: String, kind: String) = sp.getString("touch.$hand.$kind", "")!!
    fun saveTouch(hand: String, kind: String, v: String) = sp.edit().putString("touch.$hand.$kind", v).apply()
    fun clearTouch(hand: String?) = sp.edit().apply {
        sp.all.keys.filter { it.startsWith("touch." + (hand ?: "")) }.forEach { remove(it) }
        sp.all.keys.filter { it.startsWith("flick." + (hand ?: "")) || it.startsWith("tune.context." + (hand ?: "")) }.forEach { remove(it) }
        putInt("touchGen", sp.getInt("touchGen", 0) + 1)
    }.apply()
    val touchGen get() = sp.getInt("touchGen", 0)
}
