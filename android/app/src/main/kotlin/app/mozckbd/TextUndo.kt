package app.mozckbd

/** 一回限りの編集。保存せず、同じ欄に同じカーソルと前後の文字がある場合だけ戻す。 */
internal data class TextUndo(val start: Int, val removed: String, val inserted: String, val before: String, val after: String, val label: String) {
    val caret get() = start + inserted.length
}
internal fun deletionUndo(s: SelectedRange): TextUndo? {
    if (s.text.isNotEmpty()) return TextUndo(s.start, s.text, "", s.before, s.after, "削除")
    if (s.before.isEmpty() || s.start <= 0) return null
    val n = Character.charCount(s.before.codePointBefore(s.before.length))
    if (n > s.start) return null
    return TextUndo(s.start - n, s.before.takeLast(n), "", s.before.dropLast(n), s.after, "削除")
}
