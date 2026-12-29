package app.mozckbd

import android.content.Context
import org.tukaani.xz.XZInputStream
import java.io.File

/** 同梱した辞書を、最初の1回（と更新後）だけ読める場所に取り出す */
object Engine {
    init { System.loadLibrary("kbdmozc") }

    fun data(c: Context) = unpack(c, "mozc", "mozc.data.xz")

    /** xz で縮めて入れてある辞書を取り出す。前の版の分は消す */
    @Synchronized fun unpack(c: Context, name: String, asset: String): File {
        val stamp = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
        val f = File(c.filesDir, "$name-$stamp.data")
        if (!f.exists()) {
            c.filesDir.listFiles { x -> x.name.startsWith("$name-") }?.forEach { it.delete() }
            val t = File(c.filesDir, "$name-tmp")
            XZInputStream(c.assets.open(asset).buffered(1 shl 16)).use { i -> t.outputStream().use { i.copyTo(it, 1 shl 20) } }
            check(t.renameTo(f))
        }
        return f
    }
}
