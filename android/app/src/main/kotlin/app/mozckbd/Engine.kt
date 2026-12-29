package app.mozckbd

import android.content.Context
import java.io.File

/** 同梱した辞書を、最初の1回（と更新後）だけ読める場所に取り出す */
object Engine {
    init { System.loadLibrary("kbdmozc") }

    @Synchronized fun data(c: Context): File {
        val stamp = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
        val f = File(c.filesDir, "mozc-$stamp.data")
        if (!f.exists()) {
            c.filesDir.listFiles { x -> x.name.startsWith("mozc-") }?.forEach { it.delete() }
            val t = File(c.filesDir, "mozc-tmp")
            c.assets.open("mozc.data").use { i -> t.outputStream().use { i.copyTo(it, 1 shl 20) } }
            t.renameTo(f)
        }
        return f
    }
}
