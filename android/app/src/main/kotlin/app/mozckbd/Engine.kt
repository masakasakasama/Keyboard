package app.mozckbd

import android.content.Context
import org.tukaani.xz.XZInputStream
import java.io.File
import java.util.zip.CRC32

/** 同梱した辞書を、最初の1回と、中身が変わったときだけ、読める場所に取り出す */
object Engine {
    init { System.loadLibrary("kbdmozc") }
    @JvmStatic private external fun nativeUnpack(from: ByteArray, to: ByteArray): Boolean

    fun data(c: Context) = unpack(c, "mozc", "mozc.data.xz")

    /**
     * 縮めて入れてある辞書を取り出す。前の版の分は消す。
     * アプリを更新しても、その辞書の中身が同じなら、取り出してあるものをそのまま使う
     */
    fun unpack(c: Context, name: String, asset: String): File = synchronized(name.intern()) {
        val now = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
        val mark = File(c.filesDir, "$name.at"); val (at, last) = runCatching { mark.readText().split('\t') }.getOrNull()?.takeIf { it.size == 2 } ?: listOf("", "")
        if (at == "$now" && last.isNotEmpty()) File(c.filesDir, last).let { if (it.exists()) return it }
        val sum = CRC32(); var size = 0L; val b = ByteArray(1 shl 18)
        c.assets.open(asset).use { i -> while (true) { val n = i.read(b); if (n < 0) break; sum.update(b, 0, n); size += n } }
        val f = File(c.filesDir, "$name-%08x-%x.data".format(sum.value, size))
        if (!f.exists()) {
            c.filesDir.listFiles { x -> x.name.startsWith("$name-") }?.forEach { it.delete() }
            val t = File(c.filesDir, "$name-tmp")
            if (asset.endsWith(".kp")) {
                val p = File(c.filesDir, "$name-packed"); c.assets.open(asset).use { i -> p.outputStream().use { i.copyTo(it, 1 shl 18) } }
                check(nativeUnpack(p.path.toByteArray(), t.path.toByteArray())); p.delete()
            } else XZInputStream(c.assets.open(asset).buffered(1 shl 16)).use { i -> t.outputStream().use { i.copyTo(it, 1 shl 20) } }
            check(t.renameTo(f))
        }
        mark.writeText("$now\t${f.name}")
        return f
    }
}
