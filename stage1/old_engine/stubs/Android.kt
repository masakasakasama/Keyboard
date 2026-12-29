// 前回版の Kotlin をそのまま PC で動かすための、最小限の Android の代役。
package android.content

import java.io.File
import java.io.InputStream

interface SharedPreferences {
    val all: Map<String, *>
    fun getInt(k: String, d: Int): Int
    fun edit(): Editor
    interface Editor {
        fun putInt(k: String, v: Int): Editor
        fun putBoolean(k: String, v: Boolean): Editor
        fun remove(k: String): Editor
        fun clear(): Editor
        fun apply()
    }
}

class MemPrefs : SharedPreferences, SharedPreferences.Editor {
    private val m = LinkedHashMap<String, Any>()
    override val all: Map<String, *> get() = m
    override fun getInt(k: String, d: Int) = m[k] as? Int ?: d
    override fun edit() = this
    override fun putInt(k: String, v: Int) = apply { m[k] = v }
    override fun putBoolean(k: String, v: Boolean) = apply { m[k] = v }
    override fun remove(k: String) = apply { m.remove(k) }
    override fun clear() = apply { m.clear() }
    override fun apply() {}
}

class AssetManager(private val dir: String) {
    fun open(name: String): InputStream = File(dir, name).inputStream()
}

class Context(assetDir: String) {
    companion object { const val MODE_PRIVATE = 0 }
    val assets = AssetManager(assetDir)
    val applicationContext: Context get() = this
    private val prefs = MemPrefs()
    fun getSharedPreferences(n: String, m: Int): SharedPreferences = prefs
}
