package app.mozckbd

import android.content.Context

class Prefs(c: Context) : EnglishComposer.Store {
    val sp = c.getSharedPreferences("kbd", Context.MODE_PRIVATE)
    var hand: String get() = sp.getString("hand", "both")!!; set(v) = sp.edit().putString("hand", v).apply()
    var qwertyJa: Boolean get() = sp.getBoolean("qwertyJa", false); set(v) = sp.edit().putBoolean("qwertyJa", v).apply()
    var smartKeys: Boolean get() = sp.getBoolean("smartKeys", true); set(v) = sp.edit().putBoolean("smartKeys", v).apply()
    /** 次に来やすいキーを押しやすくする強さ。0 なし / 1 小 / 2 中 / 3 大 */
    var keyPower: Int get() = sp.getInt("keyPower", if (smartKeys) 2 else 0); set(v) = sp.edit().putInt("keyPower", v).apply()
    /** 自分の言い回しを覚える / コピーした文の言葉を候補に出す */
    var habits: Boolean get() = sp.getBoolean("habits", true); set(v) = sp.edit().putBoolean("habits", v).apply()
    var copyWords: Boolean get() = sp.getBoolean("copyWords", true); set(v) = sp.edit().putBoolean("copyWords", v).apply()
    var purged: Boolean get() = sp.getBoolean("purged2", false); set(v) = sp.edit().putBoolean("purged2", v).apply()
    /** 先読みの強さ。0 なし / 1 小 / 2 中 / 3 大 */
    var ahead: Int get() = sp.getInt("ahead", 2); set(v) = sp.edit().putInt("ahead", v).apply()
    /** かなから数字を開いたとき、横並びにする（最後に使ったほう） */
    var flatNum: Boolean get() = sp.getBoolean("flatNum", false); set(v) = sp.edit().putBoolean("flatNum", v).apply()
    /** キーボードの横幅（画面の何%か） */
    var wide: Int get() = sp.getInt("wide", 100); set(v) = sp.edit().putInt("wide", v).apply()
    var emojiRecent: List<String> get() = sp.getString("emoji", "")!!.split(' ').filter { it.isNotEmpty() }; set(v) = sp.edit().putString("emoji", v.joinToString(" ")).apply()
    /** 最後に使っていたのが英語なら true。次に開いたときも同じ言語で始める */
    var english: Boolean get() = sp.getBoolean("english", false); set(v) = sp.edit().putBoolean("english", v).apply()
    var personal: Boolean get() = sp.getBoolean("personal", true); set(v) = sp.edit().putBoolean("personal", v).apply()
    /** 新しい方向学習、入力統計は明示的にオンにしたときだけ使う。 */
    var flickAdaptive: Boolean get() = sp.getBoolean("flickAdaptive", false); set(v) { sp.edit().putBoolean("flickAdaptive", v).apply() }
    var inputStats: Boolean get() = sp.getBoolean("inputStats", false); set(v) { sp.edit().putBoolean("inputStats", v).putInt("statsGen", statsGen + 1).apply() }
    val statsGen get() = sp.getInt("statsGen", 0)
    fun counters() = InputCounters(sp.getLong("stats.keys", 0), sp.getLong("stats.deletes", 0), sp.getLong("stats.candidates", 0), sp.getLong("stats.adjusted", 0))
    fun addCounters(v: InputCounters, generation: Int) {
        if (!inputStats || generation != statsGen) return
        val all = counters() + v
        sp.edit().putLong("stats.keys", all.keys).putLong("stats.deletes", all.deletes)
            .putLong("stats.candidates", all.candidates).putLong("stats.adjusted", all.adjusted).apply()
    }
    fun clearCounters() = sp.edit().remove("stats.keys").remove("stats.deletes").remove("stats.candidates")
        .remove("stats.adjusted").putInt("statsGen", statsGen + 1).apply()
    fun flick(hand: String) = sp.getString("flick." + hand, "")!!
    fun saveFlick(hand: String, data: String) = sp.edit().putString("flick." + hand, data).apply()
    override var enFix: Boolean get() = sp.getBoolean("enFix", true); set(v) = sp.edit().putBoolean("enFix", v).apply()
    override var enWords: String get() = sp.getString("enWords", "")!!; set(v) = sp.edit().putString("enWords", v).apply()
    /** 「残さない」モード。学習もコピーの履歴も残さない。オフにした時点より前のスクショは、後からも拾わない */
    var quiet: Boolean get() = sp.getBoolean("quiet", false); set(v) { sp.edit().putBoolean("quiet", v).apply(); if (!v) { lastShot = System.currentTimeMillis() / 1000 ; lastClip = System.currentTimeMillis() } }
    /** コピーしたものの履歴を残す / スクリーンショットも拾う（写真を見る許可が要る） / 最後に拾った時刻（秒） */
    var clips: Boolean get() = sp.getBoolean("clips", true); set(v) = sp.edit().putBoolean("clips", v).apply()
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
        sp.all.keys.filter { it.startsWith("flick." + (hand ?: "")) }.forEach { remove(it) }
        putInt("touchGen", sp.getInt("touchGen", 0) + 1)
    }.apply()
    val touchGen get() = sp.getInt("touchGen", 0)
}
