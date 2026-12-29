package app.mozckbd.updater

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import java.io.File
import kotlin.concurrent.thread

object Updater {
    const val PKG = "app.mozckbd"
    /** 画面を開いている間だけ入る。確認画面を出すときと、結果を知らせるときに使う */
    @Volatile var screen: MainActivity? = null

    /** 今入っている版。入っていなければ 0 */
    fun installed(c: Context): Long = try { c.packageManager.getPackageInfo(PKG, 0).longVersionCode } catch (e: PackageManager.NameNotFoundException) { 0 }

    /** 新しい版があれば取ってきて入れる。入れ始めたら true。裏の作業用スレッドで呼ぶ */
    @Synchronized fun run(c: Context, say: (String) -> Unit): Boolean {
        val l = Source.latest()
        if (l.code <= installed(c)) { say("最新です"); return false }
        val f = File(c.cacheDir, "new.apk")
        try {
            Source.download(l, f) { say("ダウンロード中 $it%") }
            inspect(c, f, l.code)
            say("入れています…")
            install(c, f)
        } finally { f.delete() }
        return true
    }

    /** 中身が正しいキーボードか確かめる。通信の権限が付いたものは入れない */
    private fun inspect(c: Context, f: File, code: Long) {
        val p = c.packageManager.getPackageArchiveInfo(f.path, PackageManager.GET_PERMISSIONS) ?: error("APKを読めません")
        problem(p.packageName, p.longVersionCode, code, p.requestedPermissions?.toList() ?: emptyList())?.let { error(it) }
    }
    fun problem(name: String, got: Long, want: Long, perms: List<String>): String? = when {
        name != PKG -> "別のアプリのため、入れるのを止めました"
        got != want -> "版の番号が合わないため、入れるのを止めました"
        "android.permission.INTERNET" in perms -> "通信の権限が付いているため、入れるのを止めました"
        else -> null
    }

    private fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(PKG); setSize(f.length())
            // 前回もこのアプリで入れていれば、確認なしで更新できる
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) }; s.fsync(o) }
            s.commit(PendingIntent.getBroadcast(c, id, Intent(c, ResultReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }

    /** 1日1回、Wi-Fiにつながっていて端末を使っていないときに確かめる */
    fun daily(c: Context, on: Boolean) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (!on) { js.cancel(1); return }
        if (js.getPendingJob(1) != null) return
        js.schedule(JobInfo.Builder(1, ComponentName(c, DailyJob::class.java)).setPeriodic(24 * 3600_000L)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresDeviceIdle(true).setPersisted(true).build())
    }
}

class DailyJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        thread { try { Updater.run(this) {} } catch (e: Exception) { /* 次の日にまた試す */ }; jobFinished(p, false) }
        return true
    }
    override fun onStopJob(p: JobParameters) = false
}

class ResultReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val s = Updater.screen
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (s != null) { s.say("確認画面で「更新」または「インストール」を押してください"); s.startActivity(@Suppress("DEPRECATION") i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)) }
            else c.packageManager.packageInstaller.let { p -> try { p.abandonSession(i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) } catch (e: Exception) {} }
            PackageInstaller.STATUS_SUCCESS -> s?.done("更新しました")
            PackageInstaller.STATUS_FAILURE_ABORTED -> s?.done("中止しました")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> s?.done("今入っている版と合わないため、入れられませんでした（$st）")
            PackageInstaller.STATUS_FAILURE_BLOCKED -> s?.done("端末の設定で止められました。Galaxyの「自動ブロッカー」がオンなら、オフにしてから試してください")
            else -> s?.done("入れられませんでした（$st）${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        }
    }
}
