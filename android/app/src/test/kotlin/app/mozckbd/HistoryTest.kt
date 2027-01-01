package app.mozckbd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryTest {
    private fun d(s: String) = Doc(s, s.length)

    @Test fun 何回でも戻り_続けて消した分はまとめる() {
        val h = History(); h.sync(d(""))
        h.record(d("あ"), false, 0); h.record(d("あい"), false, 100)
        h.record(d("あ"), true, 200); h.record(d(""), true, 300)
        assertEquals("あい", h.back(d(""))?.text)
        assertEquals("あ", h.back(d("あい"))?.text)
        assertEquals("", h.back(d("あ"))?.text)
        assertNull(h.back(d("")))
    }

    @Test fun 外の変化も戻せて_送信の後は戻さない() {
        val h = History(); h.sync(d("")); h.record(d("送る文"), false, 0)
        h.sync(d(""))
        assertNull(h.back(d("")))
        h.record(d("次"), false, 10)
        assertEquals("次", h.back(d("次と貼った文"))?.text)
    }

    @Test fun 二十回まで() {
        val h = History(); h.sync(d(""))
        for (i in 1..30) h.record(d("a".repeat(i)), false, i.toLong())
        assertEquals(20, h.size)
    }

    @Test fun 置き換える範囲() {
        assertEquals(Triple(1, 1, "いう"), replacement("あえ", "あいうえ"))
        assertEquals(Triple(0, 2, ""), replacement("😀", ""))
        assertEquals(Triple(1, 3, "😁"), replacement("a😀", "a😁"))
    }
}
