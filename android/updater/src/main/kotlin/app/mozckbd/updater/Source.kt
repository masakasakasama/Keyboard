package app.mozckbd.updater

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 配布欄から、版の番号とAPKを取ってくる。送る情報は無い（決まった2つのファイルを取るだけ）。 */
object Source {
    const val BASE = "https://github.com/masakasakasama/Keyboard/releases/download/yubi/"
    class Latest(val code: Long, val sha256: String)

    /** version.txt は「番号 空白 SHA-256」の1行 */
    fun parse(t: String): Latest {
        val f = t.trim().split(Regex("\\s+"))
        require(f.size == 2 && f[1].matches(Regex("[0-9a-f]{64}"))) { "版の情報が読めません" }
        return Latest(f[0].toLong(), f[1])
    }

    private fun <T> open(name: String, use: (HttpURLConnection) -> T): T {
        val c = URL(BASE + name).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000; c.useCaches = false
        try {
            check(c.responseCode == 200) { "配布欄に届きません（${c.responseCode}）" }
            check(c.url.protocol == "https") { "安全でない接続先です" }
            return use(c)
        } finally { c.disconnect() }
    }

    fun latest() = open("version.txt") { c -> parse(c.inputStream.bufferedReader().readText()) }

    /** ダウンロードして、壊れたりすり替わったりしていないか確かめる */
    fun download(want: Latest, to: File, progress: (Int) -> Unit = {}) {
        to.delete()
        val md = MessageDigest.getInstance("SHA-256")
        open("yubi-keyboard.apk") { c ->
            val all = c.contentLengthLong; var done = 0L; var last = -1
            c.inputStream.use { i -> to.outputStream().use { o ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    val n = i.read(b); if (n < 0) break
                    o.write(b, 0, n); md.update(b, 0, n); done += n
                    val p = if (all > 0) (done * 100 / all).toInt() else 0
                    if (p != last) { last = p; progress(p) }
                }
            } }
        }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != want.sha256) { to.delete(); error("ダウンロードが壊れています。もう一度試してください") }
    }
}
