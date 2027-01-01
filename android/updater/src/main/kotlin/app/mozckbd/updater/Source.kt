package app.mozckbd.updater

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 配布欄から、版の番号とAPKを取ってくる。送る情報は無い（決まったファイルを取るだけ）。 */
object Source {
    const val BASE = "https://github.com/masakasakasama/Keyboard/releases/download/yubi/"
    class Latest(val code: Long, val sha256: String)

    /** version.txt は「番号 空白 SHA-256」の1行 */
    fun parse(t: String): Latest {
        val f = t.trim().split(Regex("\\s+"))
        require(f.size == 2 && f[1].matches(Regex("[0-9a-f]{64}"))) { "版の情報が読めません" }
        return Latest(f[0].toLong(), f[1])
    }

    private fun <T> open(name: String, from: Long = 0, use: (HttpURLConnection) -> T): T {
        var missing = 0
        while (true) {
            val c = URL(BASE + name).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 30000; c.useCaches = false
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            try {
                // 新しい版への差し替えの最中は、少しの間 404 になる
                if (c.responseCode == 404 && missing++ < 5) { Thread.sleep(3000); continue }
                check(c.responseCode == 200 || from > 0 && c.responseCode == 206) { "配布欄に届きません（${c.responseCode}）" }
                check(c.url.protocol == "https") { "安全でない接続先です" }
                return use(c)
            } finally { c.disconnect() }
        }
    }

    fun latest(name: String = "version.txt") = open(name) { c -> parse(c.inputStream.bufferedReader().readText()) }

    /** 版ごとの変更の一覧 */
    fun changes(): String = open("changes.txt") { c -> c.inputStream.bufferedReader().readText() }

    /** ダウンロードする。途中で切れたら、続きから取り直す。最後に、壊れたりすり替わったりしていないか確かめる */
    fun download(want: Latest, to: File, name: String = "yubi-keyboard.apk", progress: (Int) -> Unit = {}) {
        var stuck = 0
        while (true) {
            val had = to.length()
            try { part(name, to, had, progress); break }
            catch (e: IOException) {
                stuck = if (to.length() > had) 0 else stuck + 1
                if (stuck >= 5) throw IOException("通信が切れました。もう一度押すと続きから始まります", e)
                Thread.sleep(2000)
            }
        }
        val md = MessageDigest.getInstance("SHA-256")
        to.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        if (md.digest().joinToString("") { "%02x".format(it) } != want.sha256) { to.delete(); error("ダウンロードが壊れています。もう一度試してください") }
    }

    private fun part(name: String, to: File, from: Long, progress: (Int) -> Unit) = open(name, from) { c ->
        val more = c.responseCode == 206; var done = if (more) from else 0L
        val all = c.contentLengthLong.let { if (it > 0) it + done else -1 }; var last = -1
        c.inputStream.use { i -> FileOutputStream(to, more).use { o ->
            val b = ByteArray(1 shl 16)
            while (true) {
                val n = i.read(b); if (n < 0) break
                o.write(b, 0, n); done += n
                val p = if (all > 0) (done * 100 / all).toInt() else 0
                if (p != last) { last = p; progress(p) }
            }
        } }
        if (all > 0 && done < all) throw IOException("途中で切れました")
    }
}
