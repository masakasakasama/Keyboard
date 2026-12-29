package app.mozckbd

import android.content.Context

class Prefs(c: Context) : EnglishComposer.Store {
    val sp = c.getSharedPreferences("kbd", Context.MODE_PRIVATE)
    var hand: String get() = sp.getString("hand", "both")!!; set(v) = sp.edit().putString("hand", v).apply()
    var qwertyJa: Boolean get() = sp.getBoolean("qwertyJa", false); set(v) = sp.edit().putBoolean("qwertyJa", v).apply()
    var smartKeys: Boolean get() = sp.getBoolean("smartKeys", true); set(v) = sp.edit().putBoolean("smartKeys", v).apply()
    var personal: Boolean get() = sp.getBoolean("personal", true); set(v) = sp.edit().putBoolean("personal", v).apply()
    override var enFix: Boolean get() = sp.getBoolean("enFix", true); set(v) = sp.edit().putBoolean("enFix", v).apply()
    override var enWords: String get() = sp.getString("enWords", "")!!; set(v) = sp.edit().putString("enWords", v).apply()
    /** 「残さない」モード。学習もコピーの履歴も残さない。オフにした時点より前のスクショは、後からも拾わない */
    var quiet: Boolean get() = sp.getBoolean("quiet", false); set(v) { sp.edit().putBoolean("quiet", v).apply(); if (!v) lastShot = System.currentTimeMillis() / 1000 }
    /** コピーしたものの履歴を残す / スクリーンショットも拾う（写真を見る許可が要る） / 最後に拾った時刻（秒） */
    var clips: Boolean get() = sp.getBoolean("clips", true); set(v) = sp.edit().putBoolean("clips", v).apply()
    var shots: Boolean get() = sp.getBoolean("shots", false); set(v) = sp.edit().putBoolean("shots", v).apply()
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
        putInt("touchGen", sp.getInt("touchGen", 0) + 1)
    }.apply()
    val touchGen get() = sp.getInt("touchGen", 0)
}
