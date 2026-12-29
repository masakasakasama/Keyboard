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

    init { cm.addPrimaryClipChangedListener { if (prefs.clips && !prefs.quiet) grab() } }

    fun file(i: Item) = File(dir, i.id)
    fun uri(i: Item): Uri = Uri.parse("content://$AUTHORITY/${i.id}")

    /** 今クリップボードにあるものを履歴に入れる */
    private fun grab() {
        val clip = try { cm.primaryClip } catch (e: Exception) { null } ?: return
        // パスワード管理アプリなどが「見せないで」と印を付けたものは残さない
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        val it = if (clip.itemCount > 0) clip.getItemAt(0) else return
        val u = it.uri
        if (u != null) {
            if (u.authority == AUTHORITY) return
            val mime = (0 until clip.description.mimeTypeCount).map { n -> clip.description.getMimeType(n) }.firstOrNull { m -> m.startsWith("image/") && m != "image/*" }
                ?: try { c.contentResolver.getType(u) } catch (e: Exception) { null }
            if (mime?.startsWith("image/") == true) { worker.execute { try { c.contentResolver.openInputStream(u)?.use { s -> image(s, mime) } } catch (e: Exception) {} }; return }
        }
        val t = it.text?.toString() ?: return
        if (t.isNotBlank() && t.length <= 100_000) worker.execute { add(Item("t" + hash(t.toByteArray()), t, null, System.currentTimeMillis())) }
    }

    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).take(12).joinToString("") { "%02x".format(it) }

    /** 画像は写しを取っておく。元が消えても貼り付けられる */
    private fun image(s: InputStream, mime: String, time: Long = System.currentTimeMillis()) {
        val b = s.readNBytes(MAX_IMAGE + 1); if (b.isEmpty() || b.size > MAX_IMAGE) return
        val id = "i" + hash(b); File(dir, id).writeBytes(b)
        add(Item(id, null, mime, time))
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

    /** 許可されているときだけ、新しいスクリーンショットを履歴に入れる */
    fun scan() { if (prefs.clips && prefs.shots && !prefs.quiet && allowed(c)) worker.execute { try { shots() } catch (e: Exception) {} } }
    private fun shots() {
        val from = prefs.lastShot
        c.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.MIME_TYPE),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.DATE_ADDED} > ? AND ${MediaStore.Images.Media.IS_PENDING} = 0", arrayOf("%Screenshots%", from.toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { q ->
            var n = 0
            while (q.moveToNext() && n++ < 10) {
                val at = q.getLong(1)
                c.contentResolver.openInputStream(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, q.getLong(0)))?.use { image(it, q.getString(2) ?: "image/png", at * 1000) }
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
