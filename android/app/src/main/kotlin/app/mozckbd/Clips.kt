package app.mozckbd

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/** コピーした文字と画像の履歴。端末の中（このアプリだけが読める場所）にだけ保存する。 */
class Clips private constructor(private val c: Context) {
    class Item(val id: String, val text: String?, val mime: String?, val time: Long) {
        val isImage get() = mime != null
    }

    private val dir = File(c.filesDir, "clips").apply { mkdirs() }
    private val index = File(dir, "index.json")
    private val prefs = Prefs(c)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val cm = c.getSystemService(ClipboardManager::class.java)
    @Volatile var items: List<Item> = read(); private set
    var onChange: (() -> Unit)? = null

    /** いま打っている欄が、ほかの利用者の側（セキュアフォルダなど）のアプリか */
    var typingElsewhere: () -> Boolean = { false }
    /** 通常の画面かどうかを確かめる許可がなくて、記録を止めている */
    val unsure get() = prefs.clips && prefs.mainOnly && !MainSide.allowed(c)
    private fun mine(from: Long, to: Long) = !prefs.mainOnly || MainSide.during(c, from, to)

    init { cm.addPrimaryClipChangedListener { if (prefs.clips && !prefs.quiet) grab(prefs.mainOnly && typingElsewhere()) } }

    fun file(i: Item) = File(dir, i.id)
    fun uri(i: Item): Uri = Uri.parse("content://$AUTHORITY/${i.id}")

    /** キーボードが動いていない間にコピーされたものを、開いたときに入れる */
    fun catchUp() { if (prefs.clips && !prefs.quiet) { val t = try { cm.primaryClipDescription?.timestamp ?: 0L } catch (e: Exception) { 0L }; if (t > prefs.lastClip) grab() } }

    /** 今クリップボードにあるものを履歴に入れる */
    private fun grab(elsewhere: Boolean = false) {
        val clip = try { cm.primaryClip } catch (e: Exception) { null } ?: return
        prefs.lastClip = maxOf(prefs.lastClip, clip.description.timestamp); problem = null
        // パスワード管理アプリなどが「見せないで」と印を付けたものは残さない
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        if (elsewhere) return
        val at = clip.description.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis()
        val all = List(clip.itemCount) { clip.getItemAt(it) }
        val images = all.mapNotNull { it.uri ?: it.intent?.data }.filter { it.scheme == "content" || it.scheme == "file" || it.scheme == "android.resource" }
        if (images.any { it.authority == AUTHORITY }) return
        if (prefs.mainOnly && all.any { i -> (i.uri ?: i.intent?.data)?.let(MainSide::foreign) == true }) return
        if (images.isNotEmpty()) {
            val named = (0 until clip.description.mimeTypeCount).map { clip.description.getMimeType(it) }
            worker.execute {
                if (!mine(at, at)) return@execute
                var got = false; var why: String? = null
                // 種類が書かれていなくても、中身を見て画像なら入れる
                for (u in images.take(10).reversed()) try {
                    c.contentResolver.openInputStream(u)?.use { got = image(it) || got }
                } catch (e: Exception) { why = e.javaClass.simpleName }
                val looksImage = named.any { it.startsWith("image/") } || images.any { u -> try { c.contentResolver.getType(u)?.startsWith("image/") == true } catch (e: Exception) { false } }
                problem = if (got || !looksImage) null else "コピーした画像を読めませんでした（${why ?: "中身なし"}）。"
                main.post { onChange?.invoke() }
                if (!got) all.firstOrNull()?.text?.let { text(it, at) }
            }
            return
        }
        all.firstOrNull()?.let { it.text ?: it.htmlText?.let { h -> android.text.Html.fromHtml(h, 0) } }?.let { text(it, at) }
    }
    /** 画像を読めなかったときの理由。一覧に出す */
    @Volatile var problem: String? = null; private set

    private fun text(s: CharSequence, at: Long) {
        val t = s.toString()
        if (t.isNotBlank() && t.length <= 100_000) worker.execute { if (mine(at, at)) add(Item("t" + hash(t.toByteArray()), t, null, System.currentTimeMillis())) }
    }

    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).take(12).joinToString("") { "%02x".format(it) }

    /** 画像は写しを取っておく。元が消えても貼り付けられる。大きすぎる写真は縮める。画像でなければ false */
    private fun image(s: InputStream, time: Long = System.currentTimeMillis()): Boolean {
        val tmp = File(dir, "new.tmp"); tmp.outputStream().use { s.copyTo(it) }
        try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(tmp.path, o)
            var mime = o.outMimeType ?: return false
            if (tmp.length() > MAX_IMAGE) {
                o.inSampleSize = 2; while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > 4096) o.inSampleSize *= 2
                o.inJustDecodeBounds = false; val b = BitmapFactory.decodeFile(tmp.path, o) ?: return false
                tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }; b.recycle(); mime = "image/jpeg"
            }
            val b = tmp.readBytes(); val id = "i" + hash(b); File(dir, id).writeBytes(b)
            add(Item(id, null, mime, time)); return true
        } finally { tmp.delete() }
    }

    @Synchronized private fun add(i: Item) {
        val l = (listOf(i) + items.filter { it.id != i.id }).sortedByDescending { it.time }
        var img = 0
        save(l.filter { !it.isImage || ++img <= MAX_IMAGES }.take(MAX_ITEMS))
    }
    private fun save(l: List<Item>) {
        val keep = l.map { it.id }.toSet()
        items = l
        val t = File(dir, "index.tmp")
        t.writeText(JSONArray(l.map { JSONObject().put("id", it.id).put("text", it.text).put("mime", it.mime).put("time", it.time) }).toString()); t.renameTo(index)
        dir.listFiles { f -> f.name.startsWith("i") && f.name != "index.json" && f.name != "index.tmp" && f.name !in keep }?.forEach { it.delete() }
        main.post { onChange?.invoke() }
    }
    private fun read(): List<Item> = try {
        val a = JSONArray(index.readText())
        List(a.length()) { a.getJSONObject(it).let { o -> Item(o.getString("id"), if (o.has("text")) o.getString("text") else null, if (o.has("mime")) o.getString("mime") else null, o.getLong("time")) } }
            .filter { !it.isImage || file(it).exists() }
    } catch (e: Exception) { emptyList() }

    fun remove(i: Item) = worker.execute { synchronized(this) { save(items.filter { it.id != i.id }) } }
    fun clear() = worker.execute { synchronized(this) { save(emptyList()) } }

    val secret get() = prefs.quiet
    val shotsOn get() = prefs.clips && prefs.shots && allowed(c)
    private var watching = false
    /** キーボードを出したまま撮ったスクリーンショットも、すぐ入れる */
    private fun watch() {
        if (watching) return
        watching = true
        c.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, object : android.database.ContentObserver(main) {
            private val run = Runnable { scan() }
            override fun onChange(self: Boolean) { main.removeCallbacks(run); main.postDelayed(run, 700) }
        })
    }

    /** 許可されているときだけ、新しいスクリーンショットを履歴に入れる */
    fun scan() { if (prefs.clips && prefs.shots && !prefs.quiet && !unsure && allowed(c)) { watch(); worker.execute { try { shots() } catch (e: Exception) { problem = "スクショを読めませんでした（${e.javaClass.simpleName}）。"; main.post { onChange?.invoke() } } } } }
    private fun shots() {
        val from = prefs.lastShot
        c.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.MIME_TYPE),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.DATE_ADDED} > ? AND ${MediaStore.Images.Media.IS_PENDING} = 0", arrayOf("%Screenshots%", from.toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { q ->
            var n = 0
            while (q.moveToNext() && n++ < 10) {
                val at = q.getLong(1)
                // 記録の時刻は秒までで、撮ってから少し遅れるので、前後も含めて確かめる
                if (mine(at * 1000 - 3000, at * 1000 + 999)) c.contentResolver.openInputStream(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, q.getLong(0)))?.use { image(it, at * 1000) }
                if (at > prefs.lastShot) prefs.lastShot = at
            }
        }
    }

    /** 一覧に出す小さな絵 */
    fun thumb(i: Item, px: Int, done: (Bitmap) -> Unit) = worker.execute {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file(i).path, o)
        o.inSampleSize = (minOf(o.outWidth, o.outHeight) / px).coerceAtLeast(1).takeHighestOneBit(); o.inJustDecodeBounds = false
        BitmapFactory.decodeFile(file(i).path, o)?.let { b -> main.post { done(b) } }
    }

    /** 画像を直接受け取れない欄のために、クリップボードに入れる */
    fun toClipboard(i: Item) = cm.setPrimaryClip(ClipData(ClipDescription("image", arrayOf(i.mime)), ClipData.Item(uri(i))))

    companion object {
        const val AUTHORITY = "app.mozckbd.clips"
        const val MAX_ITEMS = 50; const val MAX_IMAGES = 20; const val MAX_IMAGE = 20_000_000
        private var one: Clips? = null
        fun get(c: Context): Clips = one ?: Clips(c.applicationContext).also { one = it }
        val permission get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        fun allowed(c: Context) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }
}

/** 貼り付け先のアプリに、選んだ画像1枚だけを渡す */
class ClipProvider : ContentProvider() {
    private fun item(u: Uri) = u.lastPathSegment?.let { id -> Clips.get(context!!).items.firstOrNull { it.id == id && it.isImage } }
    override fun onCreate() = true
    override fun getType(u: Uri) = item(u)?.mime
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor? = item(u)?.let { ParcelFileDescriptor.open(Clips.get(context!!).file(it), ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = item(u)?.let { i ->
        val cols = p ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        MatrixCursor(cols).apply { addRow(cols.map { when (it) { OpenableColumns.DISPLAY_NAME -> i.id + "." + i.mime!!.substringAfter('/'); OpenableColumns.SIZE -> Clips.get(context!!).file(i).length(); else -> null } }) }
    }
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
