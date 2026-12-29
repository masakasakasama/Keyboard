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
        assertNull(Updater.problem("app.mozckbd.updater", 2, 2, listOf("android.permission.INTERNET"), "app.mozckbd.updater"))
    }
    @Test fun 画面と自動更新の予約() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("updater.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val js = RuntimeEnvironment.getApplication().getSystemService(JobScheduler::class.java)
        assertNotNull(js.getPendingJob(1)); Updater.daily(a, false); assertNull(js.getPendingJob(1))
    }
}
