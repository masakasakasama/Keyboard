package app.mozckbd

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainSideTest {
    private fun on(t: Long, app: String = "chrome") = MainSide.Event(t, true, app, "Main")
    private fun off(t: Long, app: String = "chrome") = MainSide.Event(t, false, app, "Main")
    private fun at(t: Long, vararg e: MainSide.Event) = MainSide.proven(e.toList(), t, t)

    @Test fun 通常の画面なら残す() {
        assertTrue(at(5000, on(1000)))
        assertTrue("切り替えた後", at(5000, on(1000), off(2000), on(2300, "line")))
        assertTrue("後からセキュアフォルダに移っても、前のコピーは残す", at(5000, on(1000), off(6000)))
    }
    @Test fun セキュアフォルダなら残さない() {
        assertFalse("記録がない", at(5000))
        assertFalse("前のアプリが退いた後", at(5000, on(1000), off(2000)))
        assertFalse("戻ってから調べても残さない", at(5000, on(1000), off(2000), on(9000)))
        assertFalse("セキュアフォルダの入口", at(5000, on(1000), on(2000, "com.samsung.knox.securefolder")))
        assertFalse("再起動の後", at(5000, on(1000), off(2000, "")))
    }
    @Test fun スクショは撮る前からの間を見る() {
        assertFalse("撮ってすぐ通常の画面に戻った", MainSide.proven(listOf(on(1000), off(2000), on(9500)), 7000, 9999))
        assertTrue("アプリを切り替えただけ", MainSide.proven(listOf(on(1000), off(8000), on(8300, "line")), 7000, 9999))
    }
}
