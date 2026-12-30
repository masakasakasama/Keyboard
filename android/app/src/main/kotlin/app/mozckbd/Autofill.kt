package app.mozckbd

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi

/**
 * 自動入力（Samsung Pass や Google のパスワードなど）の候補を、候補の行に出す。
 * 候補の絵は Android と自動入力のアプリが描き、押すと直接アプリの欄に入る。このキーボードは中身を読めない。
 */
class Autofill(private val c: Context, private val changed: (List<View>) -> Unit) {
    private var turn = 0

    fun request(secret: Boolean): InlineSuggestionsRequest {
        val pal = Palette(c, secret); val dp = c.resources.displayMetrics.density; fun px(v: Int) = (v * dp).toInt()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(ViewStyle.Builder().setBackground(chip(pal)).setPadding(px(8), 0, px(8), 0).build())
            .setChipStyle(ViewStyle.Builder().setBackground(chip(pal)).setPadding(px(12), 0, px(12), 0).build())
            .setTitleStyle(TextViewStyle.Builder().setTextColor(pal.ink).setTextSize(15f).build())
            .setSubtitleStyle(TextViewStyle.Builder().setTextColor(pal.sub).setTextSize(12f).build())
            .build()
        val styles: Bundle = UiVersions.newStylesBuilder().addStyle(style).build()
        val spec = InlinePresentationSpec.Builder(Size(px(40), px(HEIGHT)), Size(px(300), px(HEIGHT))).setStyle(styles).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
    }
    private fun chip(pal: Palette) = Icon.createWithResource(c, R.drawable.chip).setTint(pal.key)

    /** 届いた候補を画面の部品にする。描き終わる順はばらばらなので、元の順に並べ直す */
    fun show(r: InlineSuggestionsResponse): Boolean {
        val list = r.inlineSuggestions; clear(); if (list.isEmpty()) return false
        val mine = turn; val got = arrayOfNulls<View>(list.size)
        list.forEachIndexed { i, s ->
            s.inflate(c, Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), c.mainExecutor) { v -> if (mine == turn && v != null) { got[i] = v; changed(got.filterNotNull()) } }
        }
        return true
    }
    /** 欄が変わったとき。遅れて届いた前の欄の候補も捨てる */
    fun clear() { turn++; changed(emptyList()) }

    companion object {
        const val HEIGHT = 36
        /** 候補は画面とは別の層に描かれるので、横に送ったときに行の外へはみ出さないよう切り取る */
        fun clip(frame: ViewGroup, v: View) {
            val r = Rect(); frame.getDrawingRect(r); frame.offsetRectIntoDescendantCoords(v, r)
            v.clipBounds = if (r.intersect(0, 0, v.width, v.height)) r else Rect()
        }
    }
}
