package app.mozckbd

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.net.Uri
import android.os.Process

/**
 * コピーやスクショが、通常の画面（このアプリと同じ利用者の側）で行われたかを確かめる。
 * 使用状況の記録には自分の側のアプリしか出ないので、セキュアフォルダが前に出ている間は「前のアプリなし」になる。
 * 確かめられないときは、通常の画面ではないものとして扱う。
 */
object MainSide {
    class Event(val time: Long, val resumed: Boolean, val app: String, val screen: String)

    private const val LOOK_BACK = 12 * 3600_000L
    private const val GAP = 1000L   // アプリの切り替えで、前のアプリが一瞬なくなる間

    fun allowed(c: Context) = try {
        c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false }

    /** from から to まで、通常の画面のアプリが前に出ていたか */
    fun during(c: Context, from: Long, to: Long): Boolean = try {
        val q = if (allowed(c)) c.getSystemService(UsageStatsManager::class.java).queryEvents(from - LOOK_BACK, to + 1) else null
        val l = ArrayList<Event>(); val e = UsageEvents.Event()
        while (q != null && q.getNextEvent(e)) when (e.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> l += Event(e.timeStamp, true, e.packageName, e.className ?: "")
            UsageEvents.Event.ACTIVITY_PAUSED -> l += Event(e.timeStamp, false, e.packageName, e.className ?: "")
            UsageEvents.Event.DEVICE_SHUTDOWN -> l += Event(e.timeStamp, false, "", "")
        }
        proven(l, from, to)
    } catch (e: Exception) { false }

    fun proven(events: List<Event>, from: Long, to: Long): Boolean {
        var front: Event? = null; var gone = Long.MIN_VALUE / 2
        for (e in events) {
            if (e.time > to) break
            if (e.resumed && !e.app.startsWith("com.samsung.knox") && !e.app.startsWith("com.samsung.android.knox")) {
                if (front == null && e.time > from && e.time - gone > GAP) return false
                front = e
            } else if (front != null && (e.resumed || e.app == "" || e.app == front.app && e.screen == front.screen)) { front = null; gone = e.time }
        }
        return front != null
    }

    /** ほかの利用者の側（セキュアフォルダなど）から来た画像には、番号が付いている（content://150@…） */
    fun foreign(u: Uri) = u.userInfo?.let { it.toIntOrNull() != user(Process.myUid()) } ?: false
    fun user(uid: Int) = uid / 100_000
}
