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
