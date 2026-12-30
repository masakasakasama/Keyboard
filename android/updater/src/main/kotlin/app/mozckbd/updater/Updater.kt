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
    /** 翻訳の追加アプリ。大きいので、入れると決めた人にだけ入れる */
    const val TRANSLATE = "app.mozckbd.translate"
    /** 翻訳を配り始めたら true にし、versionCode も増やす。それまではボタンを出さない */
    var offer = true
    /** 画面を開いている間だけ入る。確認画面を出すときと、結果を知らせるときに使う */
    @Volatile var screen: MainActivity? = null

    /** 今入っている版。入っていなければ 0 */
    fun installed(c: Context, pkg: String = PKG): Long = try { c.packageManager.getPackageInfo(pkg, 0).longVersionCode } catch (e: PackageManager.NameNotFoundException) { 0 }

    /** 新しい版があれば取ってきて入れる。入れ始めたら true。裏の作業用スレッドで呼ぶ */
    @Synchronized fun run(c: Context, wifi: Boolean = false, say: (String) -> Unit): Boolean {
        val l = Source.latest()
        if (l.code > installed(c)) { get(c, PKG, l, "yubi-keyboard.apk", "0.1.${l.code}", say); return true }
        // 翻訳は大きいので、新しくするのは Wi-Fi のときの自動更新だけ
        if (wifi && installed(c, TRANSLATE) > 0) try { if (translate(c, say)) return true } catch (e: Exception) { /* 次の日にまた試す */ }
        // キーボードが最新なら、この更新アプリ自身も新しくする
        val own = try { Source.latest("updater.txt") } catch (e: Exception) { return false }
        if (own.code <= c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode) return false
        get(c, c.packageName, own, "yubi-updater.apk", "更新アプリ", say); return true
    }

    /** 翻訳の追加アプリを入れる（新しくする）。もう最新なら false */
    @Synchronized fun translate(c: Context, say: (String) -> Unit): Boolean {
        val l = Source.latest("translate.txt"); if (l.code <= installed(c, TRANSLATE)) return false
        get(c, TRANSLATE, l, "yubi-translate.apk", "翻訳", say); return true
    }

    private fun get(c: Context, pkg: String, l: Source.Latest, name: String, label: String, say: (String) -> Unit) {
        // 取りかけのファイルは残しておき、次は続きから始める。別の版の取りかけは消す
        val f = File(c.cacheDir, "part-${l.sha256.take(16)}.apk")
        c.cacheDir.listFiles { x -> x.name.endsWith(".apk") && x != f }?.forEach { it.delete() }
        Source.download(l, f, name) { say("$label をダウンロード中 $it%") }
        try { inspect(c, f, pkg, l.code); say("$label を入れています…" + if (pkg == c.packageName) "\n終わるとこの画面は閉じます。もう一度開いてください" else ""); install(c, f, pkg) } finally { f.delete() }
    }

    /** 中身が正しいキーボードか確かめる。通信の権限が付いたものは入れない */
    private fun inspect(c: Context, f: File, pkg: String, code: Long) {
        val p = c.packageManager.getPackageArchiveInfo(f.path, PackageManager.GET_PERMISSIONS) ?: error("APKを読めません")
        problem(p.packageName, p.longVersionCode, code, p.requestedPermissions?.toList() ?: emptyList(), pkg)?.let { error(it) }
    }
    fun problem(name: String, got: Long, want: Long, perms: List<String>, pkg: String = PKG): String? = when {
        name != pkg -> "別のアプリのため、入れるのを止めました"
        got != want -> "版の番号が合わないため、入れるのを止めました"
        pkg != "app.mozckbd.updater" && "android.permission.INTERNET" in perms -> "通信の権限が付いているため、入れるのを止めました"
        else -> null
    }

    private fun install(c: Context, f: File, pkg: String) {
        val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg); setSize(f.length())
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
        thread { try { Updater.run(this, wifi = true) {} } catch (e: Exception) { /* 次の日にまた試す */ }; jobFinished(p, false) }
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
            PackageInstaller.STATUS_SUCCESS -> s?.installed()
            PackageInstaller.STATUS_FAILURE_ABORTED -> s?.done("中止しました")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> s?.done("今入っている版と合わないため、入れられませんでした（$st）")
            PackageInstaller.STATUS_FAILURE_BLOCKED -> s?.done("端末の設定で止められました。Galaxyの「自動ブロッカー」がオンなら、オフにしてから試してください")
            else -> s?.done("入れられませんでした（$st）${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        }
    }
}
