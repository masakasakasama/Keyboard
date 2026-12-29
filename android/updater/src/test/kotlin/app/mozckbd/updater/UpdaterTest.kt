package app.mozckbd.updater

import android.app.job.JobScheduler
import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdaterTest {
    @Test fun 版の情報() {
        assertEquals(16, Source.parse("16 " + "a".repeat(64) + "\n").code)
        for (bad in listOf("", "16", "x " + "a".repeat(64), "16 zz", "<html>")) assertThrows(Exception::class.java) { Source.parse(bad) }
    }
    @Test fun おかしなAPKは入れない() {
        assertNull(Updater.problem("app.mozckbd", 16, 16, emptyList()))
        assertNotNull(Updater.problem("other.app", 16, 16, emptyList()))
        assertNotNull(Updater.problem("app.mozckbd", 15, 16, emptyList()))
        assertNotNull(Updater.problem("app.mozckbd", 16, 16, listOf("android.permission.INTERNET")))
        assertNotNull(Updater.problem("app.mozckbd.translate", 1, 1, listOf("android.permission.INTERNET"), Updater.TRANSLATE)); assertNull(Updater.problem("app.mozckbd.translate", 1, 1, emptyList(), Updater.TRANSLATE))
        assertNull(Updater.problem("app.mozckbd.updater", 2, 2, listOf("android.permission.INTERNET"), "app.mozckbd.updater"))
    }
    @Test fun 翻訳の追加() {
        val c = RuntimeEnvironment.getApplication(); val pm = org.robolectric.Shadows.shadowOf(c.packageManager)
        fun put(p: String) = pm.installPackage(android.content.pm.PackageInfo().apply { packageName = p; longVersionCode = 1; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = p } })
        fun shown() = Robolectric.buildActivity(MainActivity::class.java).setup().get().window.decorView.let { v -> val o = ArrayList<android.view.View>(); v.findViewsWithText(o, "翻訳を追加する", android.view.View.FIND_VIEWS_WITH_TEXT); val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File("build/shots").apply { mkdirs() }.resolve("updater_tr${n++}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; o.any { it.visibility == android.view.View.VISIBLE } }
        assertFalse(shown()); put(Updater.PKG); assertFalse("配り始めるまでは出さない", shown()); Updater.offer = true; assertTrue(shown()); put(Updater.TRANSLATE); assertFalse(shown()); Updater.offer = false
    }
    private var n = 0
    @Test fun 画面と自動更新の予約() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("updater.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val js = RuntimeEnvironment.getApplication().getSystemService(JobScheduler::class.java)
        assertNotNull(js.getPendingJob(1)); Updater.daily(a, false); assertNull(js.getPendingJob(1))
    }
}
