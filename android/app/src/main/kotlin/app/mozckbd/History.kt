package app.mozckbd

/** 入力欄の本文（打っている途中の文字は除く）と、カーソルの位置。 */
internal data class Doc(val text: String, val cursor: Int)

/** 「戻す」用の履歴。メモリーにだけ持ち、欄が変わったら捨てる。 */
internal class History(private val max: Int = 20) {
    private val past = ArrayDeque<Doc>()
    private var now: Doc? = null
    private var deletedAt = -1L

    val size get() = past.size
    fun reset(doc: Doc? = null) { past.clear(); now = doc; deletedAt = -1 }

    /** キーを押す前。キーボードの外で本文が変わっていたら（送信など）、前には戻せないので捨てる */
    fun sync(doc: Doc) { if (now?.text != doc.text) reset(doc) else now = doc }

    /** 書き換えた後。続けて消した分は、まとめて1回にする */
    fun record(doc: Doc, deleted: Boolean, time: Long) {
        val old = now ?: run { now = doc; return }
        now = doc
        if (doc.text == old.text) return
        if (doc.text.isEmpty() && !deleted) { reset(doc); return }   // 送信などで欄が空になった
        val more = deleted && deletedAt >= 0 && time - deletedAt < 1000
        if (!more) { past.addLast(old); if (past.size > max) past.removeFirst() }
        deletedAt = if (deleted) time else -1
    }

    /** 1つ前の状態。今の本文が覚えているものと違えば、何も戻さない */
    fun back(current: Doc): Doc? {
        if (current.text != now?.text) { reset(current); return null }
        val doc = past.removeLastOrNull() ?: return null
        now = doc; deletedAt = -1
        return doc
    }
}

/** from を to にするための置き換え。start..end（from の中）を text にする */
internal fun replacement(from: String, to: String): Triple<Int, Int, String> {
    val most = minOf(from.length, to.length)
    var head = 0
    while (head < most && from[head] == to[head]) head++
    if (head > 0 && Character.isHighSurrogate(from[head - 1])) head--   // 絵文字の途中では切らない
    var tail = 0
    while (tail < most - head && from[from.length - 1 - tail] == to[to.length - 1 - tail]) tail++
    if (tail > 0 && Character.isLowSurrogate(from[from.length - tail])) tail--
    return Triple(head, from.length - tail, to.substring(head, to.length - tail))
}
