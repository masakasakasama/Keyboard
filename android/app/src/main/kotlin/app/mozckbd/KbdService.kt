package app.mozckbd

import android.content.ClipDescription
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

open class KbdService : InputMethodService(), KeyboardView.Listener, Editor {
    private lateinit var prefs: Prefs
    private lateinit var comp: Composer
    private lateinit var en: EnglishComposer
    private var kb: KeyboardView? = null
    private var bar: CandidateBar? = null; private var root: LinearLayout? = null
    private var calc: CalcPanel? = null; private var look: LookPanel? = null
    @Volatile private var dict: Dict? = null
    private var wordsGen = 0             // 変換エンジンに渡した、登録した単語の版
    private var panel: ClipPanel? = null; private var emoji: EmojiPanel? = null; private var emojiSearch: EmojiSearchPanel? = null
    private lateinit var clips: Clips; private lateinit var habits: Habits; private val copy = CopyWords()
    private var chips: List<View> = emptyList(); private val autofill by lazy { Autofill(this) { chips = it; bar?.chips = it } }
    private var pasted = ""                // 「さっきコピーしたもの」を、貼り付けたら出さないようにする
    private var secret = false
    private var lastEdit = 0L
    private var plainKeys = false        // 数字・URLなどの欄。記号は半角のまま
    private val history = History()      // 「戻す」キー用
    private var depth = 0
    private var keyAt = 0L
    private var keyDeletes = false
    private var english = false          // 記号から戻るときに使う
    private var fromEnglish = false      // 英語から日本語に切り替えたばかりで、まだ何も打っていない
    private var noLearn = false
    private var expectedCaret = -1 // 自分の最後の書き込みの到着予定位置（UTF-16）
    private var textUndo: TextUndo? = null // 同じ入力欄の直前の明示的な編集だけ
    private var candidateEpoch = 0L // 入力欄・操作の世代。候補の遅い更新だけ同じ世代にする
    private fun selectionNow(): Pair<Int, Int>? {
        if (secret) return null
        val request = ExtractedTextRequest().apply { hintMaxChars = 128; hintMaxLines = 2 }
        val x = currentInputConnection?.getExtractedText(request, 0) ?: return null
        if (x.selectionStart < 0 || x.selectionEnd < 0) return null
        return (x.startOffset + x.selectionStart) to (x.startOffset + x.selectionEnd)
    }
    private fun editStart(): Int {
        if (compFrom >= 0) return compFrom
        if (expectedCaret >= 0 && (shown.isNotEmpty() || SystemClock.uptimeMillis() - lastEdit < 400 || secret)) return (expectedCaret - shownAt).coerceAtLeast(0)
        val s = selectionNow()
        return if (s != null) minOf(s.first, s.second) - shownAt else if (expectedCaret >= 0) expectedCaret - shownAt else -1
    }
    private var compFrom = -1            // 打っている途中の文字の始まりの位置

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clips = Clips.get(this)
        habits = Habits(File(filesDir, "habits.tsv")); noFix = prefs.noFixJa
        clips.typingElsewhere = { isInputViewShown && currentInputBinding?.let { MainSide.user(it.uid) != MainSide.user(android.os.Process.myUid()) } == true }
        clips.onChange = { panel?.fill(); render() }
        comp = Composer(this, ::render) { kb?.confirmTouches() }; comp.rejected = { it in noFix }; comp.forgetReading = { y -> val n = noFix.filterTo(LinkedHashSet()) { it.substringBefore('\t') != y }; if (n.size != noFix.size) { noFix = n; prefs.noFixJa = n } }; comp.reject = { y, on -> if (!noLearn && !secret && (y in noFix) != on) { noFix = if (on) noFix + y else noFix - y; prefs.noFixJa = noFix } }; comp.own = ::mine; comp.usual = ::usual; comp.copied = ::copied; comp.emoji = ::jaEmoji
        comp.postNext = { f -> later.post { f() } }
        comp.suggestionScope = { candidateEpoch.takeIf { !secret && !plainKeys && !searchingEmoji && !looking && (kb?.layout == Layout.KANA || kb?.layout == Layout.ROMAJI) } }
        English.german = prefs.german
        en = EnglishComposer(this, prefs, ::render) { kb?.confirmTouches() }; en.defer = { f -> later.post { f() } }; en.own = ::mine; en.usual = ::usual; en.copied = { w -> prefs.words.filter { it.first.lowercase().startsWith(w.lowercase()) && !secret && w.length > 1 }.map { it.second } + copied(w) }; en.emoji = { if (prefs.emojiLevel > 0 && !searchingEmoji && !English.german) EmojiWords.shown(EmojiWords.en(it)) else emptyList() }; en.onAccuracy = { kb?.englishEvent(it) }
        val main = Handler(Looper.getMainLooper())
        // 小さく縮めた表は、更新で中身が変わった直後の1回だけ取り出しに時間がかかる。変換を待たせないよう、別々に進める
        thread { runCatching { Engine.unpack(this, "kana", "kana.kp").path }.onSuccess { kana -> while (!Mozc.ready) Thread.sleep(20); main.post { Mozc.eval("fixdata", kana) } } }
        thread { runCatching { if (English.german) English.initGerman(this); English.init(this) }; main.post { if (!prefs.purged && English.ready) { en.purge(); prefs.purged = true }; render() } }
        thread {  // 辞書の取り出しと読み込みは裏で行う。終わるまでは、かなのまま打てる
            val f = Engine.data(this)
            Mozc.init(f, File(filesDir, "mozc"))
            val word = runCatching { File(filesDir, "rank.at").delete(); filesDir.listFiles { x -> x.name.startsWith("rank-") }?.forEach { it.delete() }; Engine.unpack(this, "word", "word.kp").path }.getOrNull()   // rank は前の版の表
            val stem = runCatching { Engine.unpack(this, "stem", "stem.kp").path }.getOrNull()
            EmojiWords.init(this)
            runCatching { EmojiSearch.prepare(this) }
            main.post { word?.let { Mozc.eval("worddata", it) }; stem?.let { Mozc.eval("stemdata", it) }; giveWords(); wipeIfAsked(); if (noLearn) Mozc.eval("private", "1"); if (!comp.active) comp.reset() }
        }
    }

    private fun jaEmoji(yomi: String) = EmojiWords.shown(EmojiWords.ja(yomi))
    /** 登録した単語を変換エンジンに渡す */
    /** 候補の長押し：その言葉について覚えたことを、置き場所ごとに全部消す */
    private fun forgetWord(i: Int) {
        val eng = kb?.layout == Layout.ENGLISH; val w = (if (eng) en.cands else comp.cands).getOrNull(i) ?: return; if (secret) return
        var hit = habits.remove(w); hit = copy.remove(w) || hit
        if (w in prefs.emojiRecent) { prefs.emojiRecent = prefs.emojiRecent - w; hit = true }
        val mine = prefs.words.filter { it.second != w }; if (mine.size != prefs.words.size) { prefs.words = mine; hit = true }
        hit = prefs.forgetLatin(w) || hit
        if (eng) { hit = Mozc.eval("forget", w) != null || hit; Mozc.eval("cancel") }   // 日本語の変換で使った英単語
        hit = (if (eng) en.forget(w) else comp.forget(w) { giveWords(true) }) || hit
        habits.save(); Mozc.eval("sync")
        Toast.makeText(this, if (hit) "「$w」の記憶を、使った文脈ごと全部消しました" else "「$w」の記憶は残っていません（もとの辞書の言葉です）", Toast.LENGTH_SHORT).show()
    }
    private fun giveWords(now: Boolean = false) {
        if (!Mozc.ready || wordsGen == prefs.wordsGen || comp.active && !now) return
        wordsGen = prefs.wordsGen
        Mozc.eval("words", *prefs.words.flatMap { listOf(it.first, it.second) }.toTypedArray())
    }

    // ---- 辞書の欄。開いている間は、打った文字がアプリではなくこの欄に入る ----
    protected open fun hostConnection(): InputConnection? = super.getCurrentInputConnection()
    protected open fun hostInfo(): EditorInfo? = super.getCurrentInputEditorInfo()
    private val lookInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_DONE }
    private val emojiSearchInfo = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private val searchingEmoji get() = emojiSearch?.visibility == View.VISIBLE
    private val looking get() = look?.visibility == View.VISIBLE || searchingEmoji
    override fun getCurrentInputConnection(): InputConnection? = when {
        searchingEmoji -> emojiSearch?.field?.ic
        looking -> look?.field?.ic
        else -> hostConnection()
    }
    override fun getCurrentInputEditorInfo(): EditorInfo? = when {
        searchingEmoji -> emojiSearchInfo
        looking -> lookInfo
        else -> hostInfo()
    }
    private fun openLook(translate: Boolean) {
        val l = look ?: return; if (secret) return
        emojiSearch?.close(); if (looking) { val same = l.translating == translate; l.close(); if (same) return }
        comp.submit(); en.finish(); comp.reset(); en.reset(); composed(); emoji?.close(); calc?.close(); panel?.close()
        val start = hostConnection()?.getSelectedText(0)?.toString()?.trim()?.takeIf { it.length <= if (translate) LookPanel.MAX else 60 } ?: ""
        if (dict == null) thread { dict = Dict(Engine.unpack(this, "dict", "dict.tsv.xz")) }
        l.open(start, translate); bar?.lookOn = true; setField(lookInfo, false, kb?.layout == Layout.ENGLISH); render()
    }
    private fun lookClosed() { composed(); comp.reset(); en.reset(); bar?.lookOn = false; hostInfo()?.let { setField(it, false, kb?.layout == Layout.ENGLISH) }; render() }
    private fun insert(s: String) = tracked { insertNow(s) }
    private fun insertNow(s: String) { emojiSearch?.close(); look?.close(); calc?.close(); habits.learn(); pasting = true; comp.submit(); en.finish(); comp.reset(); commit(s); pasting = false; render() }

    override fun onCreateInputView(): View {
        val k = KeyboardView(this, prefs, this); kb = k
        val h = resources.displayMetrics.density
        val b = CandidateBar(this, { tracked { textUndo = null; candidateEpoch++; later.removeCallbacks(again); k.countCandidate(); if (kb?.layout == Layout.ENGLISH) { en.pick(it); autoShift() } else { joinJapanese(); comp.pick(it) } } }, { k.saveTouches(); k.discardFlicks(); en.discardFeedback(); prefs.hand = it; k.place(); render() }, { bar?.grid?.visibility = if (it) View.VISIBLE else View.GONE },
            { panel?.let { if (it.visibility == View.VISIBLE) it.close() else { emojiSearch?.close(); emoji?.close(); clips.catchUp(); clips.scan(); it.open() } } }, { fresh()?.let(::paste) }, {
                prefs.quiet = !prefs.quiet; applyQuiet(); render(); panel?.fill()
                Toast.makeText(this, if (prefs.quiet) "シークレット：打った言葉・コピー・スクショを記録しません" else "シークレットを終了：また記録します", Toast.LENGTH_SHORT).show()
            }, ::openSettings, ::undoLast); bar = b; b.forget = ::forgetWord
        b.onPresented = { _, context -> if (qualityGen != prefs.statsGen) { qualityBuffer.clear(); qualityGen = prefs.statsGen; shownEpoch = -1; pickedEpoch = -1 }; if (qualityAllowed() && (context as? Pair<*, *>)?.first == candidateEpoch && shownEpoch != candidateEpoch) { shownEpoch = candidateEpoch; quality(TypingQuality(shown = 1)) } }
        b.onPicked = { _, context -> if (qualityAllowed() && (context as? Pair<*, *>)?.first == candidateEpoch && shownEpoch == candidateEpoch && pickedEpoch != candidateEpoch) { pickedEpoch = candidateEpoch; quality(TypingQuality(picked = 1)) } }
        k.onMoving = { b.alpha = if (it) .35f else 1f }; b.chips = chips
        val ep = EmojiPanel(this, prefs, { tracked { comp.submit(); en.finish(); comp.reset(); commit(it) } }, { onAction("back") }, shown = { bar?.visibility = if (it) View.GONE else View.VISIBLE }, search = ::openEmojiSearch); emoji = ep
        val esp = EmojiSearchPanel(this, prefs, { value -> insert(value) }, ::lookClosed, { old, now, from, to -> selected(old, old, now, now, from, to) }); emojiSearch = esp
        val cp = ClipPanel(this, clips, ::paste, { prefs.quiet = false; applyQuiet(); clips.catchUp(); clips.scan(); render() }) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra("page", "copy").putExtra("shots", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }; panel = cp
        cp.shown = { bar?.folded = it }; b.emoji = ::openEmoji
        val ca = CalcPanel(this, prefs, ::insert) { bar?.visibility = if (it) View.GONE else View.VISIBLE }; calc = ca
        look?.close()
        val lp = LookPanel(this, prefs, object : LookPanel.Host {
            override fun look(q: String) = dict?.look(q)
            override fun copied() = clips.items.firstOrNull()?.takeIf { prefs.clips && System.currentTimeMillis() - it.time < 600_000 }?.text
            override fun put(s: String) = insert(s)
            override fun register() = startActivity(Intent(this@KbdService, SettingsActivity::class.java).putExtra("page", "words").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            override fun newUpdater() { runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Translator.UPDATER_APK)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Toast.makeText(this@KbdService, "ブラウザを開けませんでした", Toast.LENGTH_SHORT).show() } }
            override fun updater() { packageManager.getLaunchIntentForPackage(Translator.UPDATER)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            override fun closed() = lookClosed()
            override fun replaced() { composed(); comp.reset(); en.reset() }
            override fun moved(old: Int, now: Int, from: Int, to: Int) = selected(old, old, now, now, from, to)
        }); look = lp
        b.stepBack = ::stepBack; b.calc = { emojiSearch?.close(); comp.submit(); en.finish(); emoji?.close(); panel?.close(); look?.close(); ca.open() }; b.look = { openLook(false) }; b.translate = { openLook(true) }
        val stage = FrameLayout(this).apply { addView(k, FrameLayout.LayoutParams(-1, -2)); clipChildren = false; for (v in listOf(b.grid, cp, ep, ca)) addView(v, FrameLayout.LayoutParams(-1, 0)) }; sizes()
        return LinearLayout(this).also { root = it }.apply { orientation = LinearLayout.VERTICAL; clipChildren = false  // キーの拡大表示を候補欄に重ねる
            setBackgroundColor(Palette(context).bg)
            // 画面下の操作バーとキーが重ならないようにする
            setOnApplyWindowInsetsListener { v, i -> lift(v, i); i }
            // 最初に開いたときは、上の知らせが届かないことがある。先に今の画面から高さを取り、付いた後にもう一度たずねる
            lift(this, getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.windowInsets)
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) = v.requestApplyInsets(); override fun onViewDetachedFromWindow(v: View) {} })
            addView(lp, LinearLayout.LayoutParams(-1, -2)); addView(esp, LinearLayout.LayoutParams(-1, -2)); addView(b, LinearLayout.LayoutParams(-1, -2)); addView(stage, LinearLayout.LayoutParams(-1, -2)) }
    }

    /** 画面下の操作バーのぶん、キーを上げる。全画面の動画などでバーが隠れていても、キーボードを開くと出てくるので空けておく */
    private fun lift(v: View, i: WindowInsets) = v.setPadding(0, 0, 0, maxOf(i.getInsets(WindowInsets.Type.systemBars()).bottom, i.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom))
    override fun onWindowShown() { super.onWindowShown(); root?.requestApplyInsets() }

    /** 高さの設定（キー・数字の段・候補の段数・画面の向き）を、重ねて出す画面にも合わせる */
    private fun sizes() {
        val b = bar ?: return; val h = resources.displayMetrics.density
        b.lines = if (prefs.twoRows && resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE) 2 else 1
        val words = CandidateBar.wordsHeight(b.lines); val key = KeyboardView.totalHeight(this, prefs)
        for ((v, x) in listOf(b.grid to 0, panel to words, emoji to CandidateBar.TOOLS + words, calc to CandidateBar.TOOLS + words)) (v as View?)?.let { it.layoutParams = it.layoutParams.apply { height = ((key + x) * h).toInt() } }
    }

    // パスワードなどの自動入力。候補の行に出す
    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle) = autofill.request(prefs.quiet)
    override fun onInlineSuggestionsResponse(r: android.view.inputmethod.InlineSuggestionsResponse) = autofill.show(r)
    override fun onStartInput(info: EditorInfo?, restarting: Boolean) { super.onStartInput(info, restarting); textUndo = null; if (!restarting) { history.reset(); autofill.clear() } }
    override fun onFinishInput() { textUndo = null; history.reset(); super.onFinishInput(); autofill.clear() }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (looking) { if (restarting) return; emojiSearch?.close(); look?.close() }
        if (!restarting) calc?.close()
        giveWords(); bar?.canTranslate = Translator.available(this); setField(info, restarting, null)
        doc()?.let(history::sync)
    }
    /** 欄の種類に合わせる。keep があれば、その言語（英語なら true）のまま */
    private fun setField(info: EditorInfo, restarting: Boolean, keep: Boolean?) {
        textUndo = null; later.removeCallbacks(again)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS; val v = info.inputType and InputType.TYPE_MASK_VARIATION
        secret = (cls == InputType.TYPE_CLASS_TEXT && v in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        wipeIfAsked()
        fieldQuiet = secret || info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        applyQuiet()
        if (!restarting) { candidateEpoch++; expectedCaret = info.initialSelStart.takeIf { it == info.initialSelEnd } ?: -1; later.removeCallbacks(again); habits.learn(); composed(); comp.reset(); en.reset() }
        else if (shown.isNotEmpty() && currentInputConnection?.getTextBeforeCursor(shownAt, 0)?.toString() != shown.take(shownAt)) forget()
        val k = kb ?: return
        panel?.close(); emoji?.close(); clips.catchUp(); clips.scan(); readCopy()
        k.startField(); k.sync(); sizes(); k.requestLayout(); k.place()
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
        val latin = secret || cls == InputType.TYPE_CLASS_TEXT && v in listOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI)
        // URL の欄と、アプリが入力の補助を断っている欄では、候補は出すが勝手には直さない。パスワードとメールの欄では何も出さない
        val uri = cls == InputType.TYPE_CLASS_TEXT && v == InputType.TYPE_TEXT_VARIATION_URI
        en.plain = latin && !uri || cls != InputType.TYPE_CLASS_TEXT
        en.noFix = uri || searchingEmoji
        // 補助を断る欄でも、文章を書く欄（複数行・送信のある欄）なら、ふつうに直す。直ったものは ⌫ で戻せる
        en.light = info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 && info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE == 0 && action() != EditorInfo.IME_ACTION_SEND
        plainKeys = numeric || latin
        k.extra = if (uri) "/" else if (latin && !secret) "@" else ""
        if (!restarting) { fromEnglish = false; english = keep ?: (latin || prefs.english); latinField = latin; go(if (numeric) (if (prefs.flatNum) Layout.SYMBOL else Layout.NUMBER) else base()) }
        k.enterLabel = when (action()) { EditorInfo.IME_ACTION_SEARCH -> "検索"; EditorInfo.IME_ACTION_SEND -> "送信"; EditorInfo.IME_ACTION_GO -> "移動"; EditorInfo.IME_ACTION_NEXT -> "次へ"; EditorInfo.IME_ACTION_DONE -> "完了"; else -> "改行" }
        if (k.layout == Layout.ENGLISH && editorEmpty()) resetEnglishAfterSend()
        render(); peek()
    }

    /** 設定画面で頼まれた「学習の消去」を行う。頼まれたことは保存してあるので、後からでも必ず消す */
    private var noFix: Set<String> = emptySet()   // 直しを断った読み
    private fun wipeIfAsked() { if (Mozc.ready && prefs.wipeDone != prefs.wipeMozc) { Mozc.eval("clear"); Mozc.eval("sync"); habits.clear(); noFix = emptySet(); prefs.noFixJa = noFix; prefs.wipeDone = prefs.wipeMozc } }

    override fun onFinishInputView(finishing: Boolean) {
        super.onFinishInputView(finishing)
        textUndo = null; candidateEpoch++; later.removeCallbacks(again)
        emojiSearch?.close(); look?.close(); calc?.close()
        if (comp.active || en.active) { finishComposing() }
        comp.reset(); en.reset(); kb?.saveTouches(); Mozc.eval("sync"); habits.learn(); habits.save(); if (lagGen == prefs.statsGen) for ((l, a) in lag) prefs.addLag(l, a); lag.clear(); saveQuality()
    }

    override fun onEvaluateFullscreenMode() = false

    /** 利用者がカーソルを動かしたら、打っている途中のものを区切る */
    override fun onUpdateSelection(os: Int, oe: Int, ns: Int, ne: Int, cs: Int, ce: Int) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce)
        // アプリの「貼り付け」など、キーボードの外の変化もここで覚える
        if (depth == 0) remember(keyDeletes && SystemClock.uptimeMillis() - keyAt < 500)
        if (!looking) selected(os, oe, ns, ne, cs, ce)
    }
    private fun selected(os: Int, oe: Int, ns: Int, ne: Int, cs: Int, ce: Int) {
        soon()
        if (kb?.layout == Layout.ENGLISH && ns == 0 && ne == 0 && cs < 0 && editorEmpty() && textUndo?.let(::matchesUndo) != true) {
            resetEnglishAfterSend(); peek(); return
        }
        // 遅れて届いた自分の編集通知だけを無視。400ms以内でも、いまの選択と
        // 一致する移動は利用者の操作として扱う。古い通知で compFrom を上書きしない。
        if (!looking && SystemClock.uptimeMillis() - lastEdit < 400) {
            val ack = ns == ne && ns == expectedCaret &&
                (if (shown.isEmpty()) cs < 0 && ce < 0 else cs >= 0 && ce - cs == shown.length && ns == cs + shownAt)
            if (ack) {
                if (shown.isNotEmpty() && cs >= 0 && ce - cs == shown.length && ns == cs + shownAt) compFrom = cs
                return
            }
            val live = selectionNow()
            if (live != null) { if (live.first != ns || live.second != ne) return }
            else {
                // 抽出テキストを返さない欄もある。変換範囲の前後が実際に一致する
                // カーソル移動だけを、書き込みの遅い通知と区別して受け取る。
                val offset = ns - cs
                val ic = currentInputConnection
                val inside = shown.isNotEmpty() && ns == ne && cs >= 0 && ce - cs == shown.length &&
                    offset in 0..shown.length &&
                    ic?.getTextBeforeCursor(offset, 0)?.toString() == shown.take(offset) &&
                    ic?.getTextAfterCursor(shown.length - offset, 0)?.toString() == shown.drop(offset)
                if (!inside) return
            }
        }
        if (textUndo?.let { ns != ne || ns != it.caret || !matchesUndo(it) } == true) { textUndo = null; render() }
        compFrom = cs; expectedCaret = ns.takeIf { it == ne } ?: -1; candidateEpoch++; later.removeCallbacks(again)
        kb?.discardFlicks(); fromEnglish = false
        if (en.active) {
            val stillHere = shown.isNotEmpty() && ns == ne && currentInputConnection?.getTextBeforeCursor(shownAt, 0)?.toString() == shown.take(shownAt)
            if (!(ns == ne && ns == ce) && !stillHere) { finishComposing(); en.reset() }
            if (ns != ne && !en.active) later.postDelayed(again, 150)
            return
        }
        if (kb?.layout == Layout.ENGLISH) { en.moved(); if (os != ns || oe != ne) autoShift(); if (ns == ne) peek() else later.postDelayed(again, 150); return }   // 文の途中へ動いたら、文頭の大文字をやめる
        // 打っている途中の文字の中をタップしたら、そこにカーソルを移して続きを打てるようにする
        if (comp.active && ns == ne && cs >= 0 && ns in cs..ce) { if (ns != ce || comp.caret != comp.comp.length) comp.moveCaret(ns - cs); return }
        if (comp.active && !(ns == ne && ns == ce)) { finishComposing(); comp.reset() }
        else if (!comp.active && (comp.cands.isNotEmpty() || comp.undoable != null)) comp.reset()
        if (ns == ne) peek() else { later.removeCallbacks(again); later.postDelayed(again, 150) }
    }
    /** 確定済みの文字を選んだら候補を出す。選択つまみの操作が止まるまで待つ。 */
    private val again = Runnable {
        if (!secret && !plainKeys && !looking && !comp.active && !en.active && kb?.layout?.sym == false) {
            selectedRange()?.text?.takeIf { it.isNotEmpty() }?.let {
                if (kb?.layout == Layout.ENGLISH) en.reselect(it) else comp.reselect(it)
            }
        }
    }

    private val later = Handler(Looper.getMainLooper())
    private val settleSoon = Runnable { tracked { if (kb?.layout == Layout.ENGLISH && !forgetIfEmptied()) en.settle() } }
    private val peekSoon = Runnable { if (kb?.layout == Layout.ENGLISH) forgetIfEmptied(); if (!comp.active && !en.active) { emptied(); if (kb?.layout == Layout.ENGLISH && kb?.shift == 0 && caps()) kb?.shift = 1; readCopy(); peek() } }
    /** 送信などで欄が空になったら、そこまでを1つの文として覚える */
    private fun emptied() { val ic = currentInputConnection ?: return; if (ic.getSelectedText(0).isNullOrEmpty() && ic.getTextBeforeCursor(1, 0)?.isEmpty() == true && ic.getTextAfterCursor(1, 0)?.isEmpty() == true) { habits.learn(); if (comp.cands.isNotEmpty() || comp.undoable != null) comp.reset() } }
    private fun mine(b: String) = if (prefs.habits && !secret && !plainKeys && !searchingEmoji) habits.next(b) else emptyList()
    private fun usual(b: String) = if (prefs.habits && !secret && !plainKeys && !searchingEmoji && b.isNotEmpty()) habits.next(b, 20, InputLevels.ownTimes(prefs.ahead)) else emptyList()
    private fun copied(s: String) = if (prefs.copyWords && !secret && !searchingEmoji) copy.match(s) else emptyList()
    /** 10分以内にコピーした文から、言葉と読みを取り出しておく */
    private fun readCopy() {
        if (!Mozc.ready || comp.active) return
        val t = clips.items.firstOrNull()?.takeIf { prefs.copyWords && prefs.clips && System.currentTimeMillis() - it.time < 600_000 }?.text
        copy.set(t) { w -> Mozc.eval("cancel"); val o = Mozc.eval("reverse", w); Mozc.eval("cancel"); o?.preedit?.map { it.key to it.value } ?: emptyList() }
    }
    /** 操作が落ち着いたら、候補が消えたままにならないように続きを出す */
    private fun soon() { later.removeCallbacks(peekSoon); later.postDelayed(peekSoon, 300) }

    /** 先読み：文の末尾にカーソルがあれば、何も打っていなくても続きを出す */
    private fun peek() {
        if (searchingEmoji) return
        val i = currentInputEditorInfo ?: return
        if (secret || plainKeys || i.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return
        comp.ahead = prefs.ahead; en.ahead = prefs.ahead
        if (currentInputConnection?.getTextAfterCursor(1, 0)?.isEmpty() != true || !currentInputConnection?.getSelectedText(0).isNullOrEmpty()) return
        if (kb?.layout == Layout.ENGLISH) { if (action() != EditorInfo.IME_ACTION_SEARCH) en.peek(); return }
        if (kb?.layout?.sym == true) return
        comp.peek()
    }

    private fun base() = if (english) Layout.ENGLISH else if (prefs.qwertyJa) Layout.ROMAJI else Layout.KANA
    private fun go(l: Layout) { comp.romaji = l == Layout.ROMAJI; kb?.german = English.german; kb?.jaSymbols = !english && !plainKeys; kb?.jaLetters = !english; kb?.padSwitch = base() == Layout.KANA && !(plainKeys && latinField); kb?.layout = l; kb?.shift = 0; if (l != Layout.SYMBOL && !(english && l == Layout.ENGLISH)) en.reset(); if (l == Layout.ENGLISH) autoShift() }
    private fun action() = currentInputEditorInfo?.imeOptions?.let { if (it and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) 0 else it and EditorInfo.IME_MASK_ACTION } ?: 0

    private var latinField = false       // メールや URL など、英字で始める欄
    private var fieldQuiet = false
    /** パスワード欄など、またはシークレットのときは、変換・英単語・指のずれのどれも覚えない */
    private fun applyQuiet() {
        val q = fieldQuiet || prefs.quiet
        if (q != noLearn) { textUndo = null; en.discardFeedback(); noLearn = q; Mozc.eval("private", if (q) "1" else "0") }
        en.learn = !q; kb?.secret = secret; kb?.quiet = q
    }

    /** 2分以内にコピーしたもの */
    private fun fresh() = clips.items.firstOrNull()?.takeIf { prefs.clips && it.id != pasted && System.currentTimeMillis() - it.time < 120_000 }

    private fun paste(i: Clips.Item) = tracked { pasteNow(i) }
    private fun pasteNow(i: Clips.Item) {
        val ic = currentInputConnection ?: return
        textUndo = null; later.removeCallbacks(again)
        comp.submit(); en.finish(); comp.reset(); en.reset(); panel?.close(); pasted = i.id
        if (!i.isImage) {
            val inserted = i.text!!
            val snapshot = undoSnapshot()
            habits.learn(); pasting = true; try { commit(inserted) } finally { pasting = false }
            snapshot?.let { rememberUndo(TextUndo(it.start, it.text, inserted, it.before, it.after, "貼り付け")) }
        }
        else {
            val ok = currentInputEditorInfo?.contentMimeTypes?.any { ClipDescription.compareMimeTypes(i.mime, it) } == true &&
                ic.commitContent(InputContentInfo(clips.uri(i), ClipDescription("画像", arrayOf(i.mime))), InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
            if (!ok) { clips.toClipboard(i); Toast.makeText(this, "この欄はキーボードからの画像に対応していません。クリップボードに入れたので、欄を長押しして「貼り付け」を試してください", Toast.LENGTH_LONG).show() }
        }
        render()
    }

    private fun render() {
        val k = kb ?: return
        bar?.quietOn = prefs.quiet; k.tint = prefs.quiet; root?.setBackgroundColor(Palette(this, prefs.quiet).bg)
        comp.ahead = prefs.ahead; en.ahead = prefs.ahead; comp.emojiLevel = prefs.emojiLevel; en.emojiLevel = prefs.emojiLevel; comp.emoji = if (prefs.emojiLevel > 0 && !plainKeys && !looking) ::jaEmoji else null; comp.smart = prefs.enterKanji && !secret && !plainKeys && !searchingEmoji
        bar?.showEmoji = k.layout == Layout.ENGLISH || k.layout == Layout.KANA
        bar?.showBack = k.layout != Layout.KANA   // かな配列には「戻す」のキーがある
        bar?.correctionNotice = if (textUndo == null && !secret && k.layout == Layout.ENGLISH) en.correctionNotice else null
        bar?.editUndo = textUndo != null
        bar?.undoable = if (secret) null else textUndo?.label ?: (if (k.layout == Layout.ENGLISH) en.undoable else comp.undoable)
        bar?.fresh = if (secret || searchingEmoji) null else fresh()?.let { it.text ?: "画像" }
        k.spaceLabel = if (comp.converting) "次候補" else if (comp.active || comp.held != null) "変換" else "空白"; k.composing = comp.active; k.stay = plainKeys
        if (k.layout == Layout.ENGLISH) {
            k.spaceLabel = if (English.german) "Deutsch" else "space"; k.enterLabel = label(true)
            bar?.waiting = en.waiting && !secret
            bar?.show(if (secret) emptyList() else en.labels, if (en.active) "-" else prefs.hand, secret, en.strong, if (en.strong > 0) en.strong else -1, candidateContext = candidateEpoch to (if (English.german) "de" else "en"))
            return
        }
        bar?.waiting = false
        if (k.layout.sym) { k.enterLabel = label(english && !plainKeys); if (english && !plainKeys) k.spaceLabel = "space" }
        bar?.show(if (secret) emptyList() else comp.labels, if (comp.active) "-" else prefs.hand, secret, candidateContext = candidateEpoch to k.layout)
        if (k.layout != Layout.ENGLISH && !k.layout.sym) k.enterLabel = if (comp.active) "確定" else k.enterLabel.takeIf { it != "確定" } ?: label()
    }
    private fun label(e: Boolean = false) = if (e) when (action()) { EditorInfo.IME_ACTION_SEARCH -> "search"; EditorInfo.IME_ACTION_SEND -> "send"; EditorInfo.IME_ACTION_GO -> "go"; EditorInfo.IME_ACTION_NEXT -> "next"; EditorInfo.IME_ACTION_DONE -> "done"; else -> "return" } else when (action()) { EditorInfo.IME_ACTION_SEARCH -> "検索"; EditorInfo.IME_ACTION_SEND -> "送信"; EditorInfo.IME_ACTION_GO -> "移動"; EditorInfo.IME_ACTION_NEXT -> "次へ"; EditorInfo.IME_ACTION_DONE -> "完了"; else -> "改行" }

    override fun onText(s: String, x: Float, y: Float) = tracked { typed(s, x, y) }
    private fun typed(s: String, x: Float, y: Float) {
        textUndo = null; later.removeCallbacks(again); candidateEpoch++
        quality(TypingQuality(keys = 1))
        soon()
        val cleared = forgetIfEmptied()
        if (!english && !(kb?.layout != Layout.ENGLISH && s[0].isDigit())) joinJapanese() else fromEnglish = false
        when (kb?.layout) {
            // 上の段の数字。打っている途中なら読みに入れ（だい3かい → 第3回）、そうでなければそのまま入れる
            Layout.KANA, Layout.ROMAJI -> if (!comp.active && s[0].isDigit()) comp.direct(s) else comp.input(s)
            Layout.ENGLISH -> { en.input(if (cleared && caps() && s.length == 1 && s[0].isLetter() && s != "ß") s.uppercase() else s, x, y); autoShift(); later.removeCallbacks(settleSoon); later.postDelayed(settleSoon, 350) }
            // 時刻（10:30）のときは半角の : にする
            else -> if (english) en.symbol(s) else comp.direct(if (s == "：" && before(1).lastOrNull()?.let { it in '0'..'9' } == true) ":" else s)
        }
        lagged()
    }

    override fun onAction(a: String) {
        if (a == "undo") { stepBack(); return }
        tracked(a == "back") { pressed(a) }
        // 改行キーで送った後は、前の文章には戻さない
        if (a == "enter" && action() > EditorInfo.IME_ACTION_NONE) history.reset()
    }
    /** 打っている途中の文字を除いた本文。確かめられない欄では null */
    private fun doc(): Doc? {
        if (secret || plainKeys || looking) return null
        val ic = currentInputConnection ?: return null
        var text: String; var at: Int
        val e = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (e?.text != null && e.startOffset == 0) { text = e.text.toString(); at = e.selectionStart }
        else {   // 全文を返さないアプリは、カーソルの前後と選択から組み立てる
            val before = ic.getTextBeforeCursor(10_000, 0) ?: return null
            val after = ic.getTextAfterCursor(10_000, 0) ?: return null
            if (before.length >= 10_000 || after.length >= 10_000) return null
            text = before.toString() + (ic.getSelectedText(0) ?: "") + after; at = before.length
        }
        if (text.length > 20_000 || at !in 0..text.length) return null
        if (shown.isEmpty()) return Doc(text, at)
        // 英語は消すと前の語が「打っている途中」に戻るので、終わるまでは覚えない
        if (en.active) return null
        val from = at - shownAt
        if (from < 0 || !text.startsWith(shown, from)) return null
        return Doc(text.removeRange(from, from + shown.length), from)
    }
    /** キーの操作の前後で本文を覚える */
    private fun tracked(deletes: Boolean = false, f: () -> Unit) {
        val outer = depth == 0
        if (outer) { keyAt = SystemClock.uptimeMillis(); keyDeletes = deletes; doc()?.let(history::sync) }
        depth++
        try { f() } finally { depth-- }
        if (outer) remember(keyDeletes)
    }
    private fun remember(deleted: Boolean) { doc()?.let { history.record(it, deleted, SystemClock.uptimeMillis()) } }
    /** 「戻す」キー。打っている途中なら打つ前に、そうでなければ1つ前の本文に戻す */
    private fun stepBack() {
        val ic = currentInputConnection ?: return
        textUndo = null; later.removeCallbacks(again); later.removeCallbacks(settleSoon); candidateEpoch++; keyAt = 0
        if (shown.isNotEmpty()) {   // 打っている途中の字も本文として扱ってから、1つ前に戻す
            ic.finishComposingText(); composed(); comp.reset(); en.reset()
        }
        val cur = doc() ?: run { undoLast(); return }
        val to = history.back(cur) ?: return
        val (start, end, text) = replacement(cur.text, to.text)
        habits.forget(); expectedCaret = to.cursor; lastEdit = SystemClock.uptimeMillis()
        ic.beginBatchEdit(); ic.setSelection(start, end); ic.commitText(text, 1); ic.setSelection(to.cursor, to.cursor); ic.endBatchEdit()
        composed(); comp.reset(); en.reset(); render()
    }
    private fun pressed(a: String) {
        if (searchingEmoji && a == "enter") { comp.submit(); en.finish(); emojiSearch?.pickFirst(); return }
        val hadUndo = textUndo != null
        textUndo = null; later.removeCallbacks(again); candidateEpoch++
        if (a == "back") quality(TypingQuality(deletes = 1))
        if (a in MOVES) fromEnglish = false
        act(a); if (hadUndo || textUndo != null) render(); soon(); lagged()
    }
    /** 指を離してから、文字を出し終えるまでの時間を数える。何を打ったかは残さない */
    private val lag = HashMap<String, LongArray>()
    private var lagGen = -1
    private val qualityVersion by lazy { packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt() }
    private var qualityGen = -1
    private var shownEpoch = -1L
    private var pickedEpoch = -1L
    private val qualityBuffer = HashMap<String, TypingQuality>()
    private fun qualityAllowed() = prefs.inputStats && !secret && !prefs.quiet && !noLearn && !plainKeys && !looking && kb?.layout?.sym == false
    private fun quality(delta: TypingQuality) {
        if (qualityGen != prefs.statsGen) { qualityBuffer.clear(); qualityGen = prefs.statsGen; shownEpoch = -1; pickedEpoch = -1 }
        if (!qualityAllowed()) return
        val l = if (kb?.layout == Layout.ENGLISH) if (English.german) "de" else "en" else "ja"
        qualityBuffer[l] = (qualityBuffer[l] ?: TypingQuality()) + delta
        if (qualityBuffer.values.sumOf { it.keys + it.deletes + it.picked } >= 24) saveQuality()
    }
    private fun saveQuality() {
        for ((l, a) in qualityBuffer) prefs.addQuality(qualityVersion, l, a, qualityGen)
        qualityBuffer.clear()
    }
    private fun lagged() {
        if (lagGen != prefs.statsGen) { lag.clear(); lagGen = prefs.statsGen }
        val t = kb?.touchedAt ?: 0; if (t <= 0 || !prefs.inputStats || secret || prefs.quiet || noLearn) return
        val d = SystemClock.uptimeMillis() - t; if (d !in 0..2000) return
        val a = lag.getOrPut(if (kb?.layout == Layout.ENGLISH) if (English.german) "de" else "en" else "ja") { LongArray(5) }
        quality(TypingQuality(lagCount = 1, lagMs = d))
        a[0]++; a[1] += d; if (d >= 17) a[2]++; if (d >= 50) a[3]++; a[4] = maxOf(a[4], d)
    }
    private fun act(a: String) {
        val ic = currentInputConnection ?: return
        forgetIfEmptied()
        if (kb?.layout == Layout.ENGLISH) {
            var done = true
            when (a) {
                "back" -> done = en.backspace()
                "space" -> en.space()
                "enter" -> { en.finish(); done = false }
                "left", "right", "slideL", "slideR", "slideU", "slideD", "sym", "abc", "emoji", "lang:ja", "lang:en", "lang:de" -> { en.finish(keep = a == "sym"); done = false }
                else -> done = false
            }
            if (done) { autoShift(); return }
        }
        when (a) {
            "back" -> if (!comp.backspace()) { val snapshot = undoSnapshot(); val undo = snapshot?.let { deletionUndo(it) }; val selection = selectionNow(); expectedCaret = selection?.let { (a,b) -> if (a != b) minOf(a,b) else (a - before(2).takeLast(2).let { if (it.length == 2 && Character.isSurrogatePair(it[0], it[1])) 2 else 1 }).coerceAtLeast(0) } ?: -1; lastEdit = SystemClock.uptimeMillis(); if (!ic.getSelectedText(0).isNullOrEmpty()) { habits.forget(); ic.commitText("", 1) } else {
                habits.cut(1)
                if (kb?.layout != Layout.ENGLISH || !ic.deleteSurroundingTextInCodePoints(1, 0)) key(KeyEvent.KEYCODE_DEL)
            }; if (kb?.layout == Layout.ENGLISH) { en.afterDeletion(); autoShift() }; undo?.let(::rememberUndo) }
            "space" -> if (!comp.convert()) { if (kb?.layout == Layout.ENGLISH || kb?.layout?.sym == true) commit(" ") else comp.direct("　"); if (kb?.layout == Layout.ENGLISH) autoShift() }
            "enter" -> if (!comp.confirm()) { val x = action(); habits.learn(); if (x > EditorInfo.IME_ACTION_NONE) ic.performEditorAction(x) else commit("\n"); comp.reset(); if (kb?.layout == Layout.ENGLISH) autoShift() }
            "left", "right" -> if (!comp.move(a)) key(if (a == "left") KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            "mod" -> if (comp.active) comp.modify() else comp.faces()
            "rev" -> if (!comp.reverse()) comp.undo()
            "flat" -> { prefs.flatNum = true; go(Layout.SYMBOL) }
            "pad" -> { comp.submit(); prefs.flatNum = false; go(Layout.NUMBER) }
            "sym" -> { comp.submit(); go(if (base() == Layout.KANA && !plainKeys && !prefs.flatNum) Layout.NUMBER else Layout.SYMBOL) }
            "abc", "lang" -> {
                comp.submit(); if (a == "lang" || kb?.layout?.sym != true) { comp.reset(); english = !english; fromEnglish = !english; if (!latinField) prefs.english = english }
                go(base()); render()   // 前の言語の候補と「空白・改行」の字を残さない
            }
            "lang:ja", "lang:en", "lang:de" -> speak(a.takeLast(2))
            "emoji" -> openEmoji()
            "slideU", "slideD" -> if (!comp.active) {  // 上下。打っている途中は動かさない。文の端では止まる
                val u = a == "slideU"; if (comp.cands.isNotEmpty() || comp.undoable != null) comp.reset()
                if ((if (u) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0))?.isEmpty() != true) key(if (u) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            }
            "slideL", "slideR" -> {  // 空白キーの滑らせ。文の端では止まる（ほかの欄へ飛ばない）
                val l = a == "slideL"
                if (!comp.move(if (l) "left" else "right")) {
                    if (comp.cands.isNotEmpty() || comp.undoable != null) comp.reset()
                    if ((if (l) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0))?.isEmpty() != true) key(if (l) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                }
            }
        }
    }
    /** 地球の長押しで選んだ言語にする。記号の画面から選んだときも、文字の画面に戻る */
    private fun speak(l: String) {
        comp.submit(); comp.reset(); en.reset(); val was = english; english = l != "ja"
        if (english) { English.german = l == "de"; prefs.german = English.german } else fromEnglish = was
        if (!latinField) prefs.english = english
        if (english && English.german && !English.ready) thread { English.initGerman(this); later.post { render(); peek() } }
        go(base()); render(); soon()
    }
    private fun openSettings() { emojiSearch?.close(); comp.submit(); en.finish(); kb?.saveTouches(); startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
    private fun openEmoji() { if (searchingEmoji) { emojiSearch?.close(); return }; comp.submit(); en.finish(); emoji?.let { if (it.visibility == View.VISIBLE) it.close() else { panel?.close(); it.open() } } }
    /** 検索文字はアプリへ送らず、共通の絵文字辞書でこの欄だけを検索する。 */
    private fun openEmojiSearch() {
        val search = emojiSearch ?: return
        if (secret || searchingEmoji) return
        emoji?.close(); look?.close(); calc?.close(); panel?.close()
        comp.submit(); en.finish(); composed(); comp.reset(); en.reset()
        search.open(); bar?.lookOn = true
        setField(emojiSearchInfo, false, kb?.layout == Layout.ENGLISH)
        render()
    }
    private fun key(c: Int) = sendDownUpKeyEvents(c)
    private fun autoShift() { val k = kb ?: return; if (k.shift != 2) k.shift = if (caps() || autoCaps() && en.gapCap) 1 else 0 }
    private fun autoCaps() = !secret && !plainKeys && currentInputEditorInfo?.let { it.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT } == true && action() != EditorInfo.IME_ACTION_SEARCH && action() != EditorInfo.IME_ACTION_GO
    /** 次の字を大文字にするか。アプリが頼んでいなくても、文章を書く欄なら文の始めは大文字にする */
    private fun caps(): Boolean {
        val i = currentInputEditorInfo ?: return false; val ic = currentInputConnection ?: return false
        if (secret) return false
        if (english && English.german && ABBR.containsMatchIn(ic.getTextBeforeCursor(12, 0) ?: "")) return false   // bzw. の後は文の始めではない
        if (ic.getCursorCapsMode(i.inputType) != 0) return true
        if (plainKeys || i.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT || action() == EditorInfo.IME_ACTION_SEARCH || action() == EditorInfo.IME_ACTION_GO) return false
        val b = ic.getTextBeforeCursor(8, 0) ?: return false; val t = b.trimEnd(' ')
        return t.isEmpty() || t.last() in "\n。！？" || t.length < b.length && t.last() in ".!?"
    }

    // ---- Editor ----
    override fun commit(text: String) { textUndo = null; val start = editStart(); expectedCaret = if (start >= 0) start + text.length else -1; if (prefs.habits && !noLearn && !plainKeys && !pasting && !looking) habits.add(text, before(30).removeSuffix(shown.take(shownAt))); lastEdit = SystemClock.uptimeMillis(); currentInputConnection?.commitText(text, 1); composed() }
    override fun commitPair(text: String) {   // 閉じる側は「入れた字の前にカーソル」と頼むので、位置を調べなくても間に来る
        val ic = currentInputConnection ?: return; val n = text.length / 2
        ic.beginBatchEdit(); commit(text.take(n)); ic.commitText(text.drop(n), 0); ic.endBatchEdit()
    }
    override fun commitPart(text: String, rest: String) {
        val ic = currentInputConnection ?: return
        // 書き込んだ直後は古い位置を返すアプリがあるので、先に調べておく
        val from = if (compFrom >= 0) compFrom else ic.getExtractedText(ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd - shownAt } ?: -1
        ic.beginBatchEdit(); commit(text); if (from >= 0) compFrom = from + text.length; compose(rest, null, 0); ic.endBatchEdit()
        if (from >= 0) expectedCaret = from + text.length
    }
    private var pasting = false
    override fun delete(n: Int) { val at = if (expectedCaret >= 0 && SystemClock.uptimeMillis() - lastEdit < 400) expectedCaret else selectionNow()?.first ?: expectedCaret; expectedCaret = if (at >= 0) (at - n).coerceAtLeast(0) else -1; habits.cut(n); lastEdit = SystemClock.uptimeMillis(); currentInputConnection?.deleteSurroundingText(n, 0) }
    override fun reopenBefore(text: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (ic.getTextBeforeCursor(text.length, 0)?.toString() != text || !ic.getSelectedText(0).isNullOrEmpty()) return false
        val e = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
        if (e.selectionStart != e.selectionEnd) return false
        val end = e.startOffset + e.selectionEnd
        if (end < text.length || !ic.setComposingRegion(end - text.length, end)) return false
        shown = text; shownAt = text.length; compFrom = end - text.length; expectedCaret = end; lastEdit = SystemClock.uptimeMillis()
        return true
    }
    /** 選択の位置・本文・前後が同じであることを確認できる欄だけを扱う。 */
    private fun snapshot(): SelectedRange? {
        if (secret || plainKeys || looking) return null
        val ic = currentInputConnection ?: return null
        val (a, b) = selectionNow() ?: return null
        val start = minOf(a, b); val end = maxOf(a, b)
        if (start < 0 || end.toLong() - start > 4096) return null
        val text = if (a == b) "" else ic.getSelectedText(0)?.toString() ?: return null
        if (text.length != end - start) return null
        val left = ic.getTextBeforeCursor(32, 0)?.toString() ?: return null
        val right = ic.getTextAfterCursor(32, 0)?.toString() ?: return null
        if (selectionNow() != (a to b)) return null
        return SelectedRange(start, end, text, left, right)
    }
    override fun selectedRange(): SelectedRange? = snapshot()?.takeIf { it.start != it.end }
    override fun afterPreedit(n: Int): String {
        if (secret) return ""
        val suffix = shown.drop(shownAt)
        val right = after(n + suffix.length)
        return if (right.startsWith(suffix)) right.drop(suffix.length) else ""
    }
    override fun replaceSelected(snapshot: SelectedRange, replacement: String): Boolean {
        if (selectedRange() != snapshot || shown.isNotEmpty()) return false
        val ic = currentInputConnection ?: return false
        val save = !noLearn
        expectedCaret = snapshot.start + replacement.length
        lastEdit = SystemClock.uptimeMillis()
        if (!ic.commitText(replacement, 1)) return false
        habits.forget(); composed()
        if (save) rememberUndo(TextUndo(snapshot.start, snapshot.text, replacement, snapshot.before, snapshot.after, "変換"))
        render()   // 候補を押した直後に ↩ を出す
        return true
    }
    private fun undoSnapshot() = if (noLearn || comp.active || en.active || shown.isNotEmpty()) null else snapshot()
    private fun matchesUndo(u: TextUndo): Boolean {
        if (secret || noLearn || plainKeys || looking) return false
        val ic = currentInputConnection ?: return false
        if (selectionNow() != (u.caret to u.caret)) return false
        return ic.getTextBeforeCursor(u.before.length + u.inserted.length, 0)?.toString() == u.before + u.inserted &&
            ic.getTextAfterCursor(u.after.length, 0)?.toString() == u.after &&
            (u.before.isNotEmpty() || ic.getTextBeforeCursor(u.inserted.length + 1, 0)?.toString() == u.inserted) &&
            (u.after.isNotEmpty() || ic.getTextAfterCursor(1, 0)?.isEmpty() == true)
    }
    private fun rememberUndo(u: TextUndo) {
        textUndo = u.takeIf { it.removed != it.inserted && it.removed.length <= 4096 && it.inserted.length <= 4096 && matchesUndo(it) }
    }
    private fun undoLast() {
        val u = textUndo
        if (u == null) { if (kb?.layout == Layout.ENGLISH) en.undo() else comp.undo(); return }
        textUndo = null; candidateEpoch++; later.removeCallbacks(again); later.removeCallbacks(settleSoon)
        if (matchesUndo(u)) {
            // 英語で削除後に残った綴りが再編集状態になっていても、確定文字を壊さずに戻す。
            finishComposing(); en.reset(); comp.reset()
            if (matchesUndo(u)) {
                habits.forget(); pasting = true
                try { if (u.inserted.isEmpty()) commit(u.removed) else replaceBefore(u.inserted, u.removed) }
                finally { pasting = false }
            }
        }
        render(); peek()
    }
    override fun after(n: Int) = currentInputConnection?.getTextAfterCursor(n, 0)?.toString().orEmpty()
    override fun deleteAfter(expected: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (ic.getTextAfterCursor(expected.length, 0)?.toString() != expected) return false
        return ic.deleteSurroundingText(0, expected.length)
    }
    override fun replaceBefore(expected: String, replacement: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (ic.getTextBeforeCursor(expected.length, 0)?.toString() != expected || !ic.getSelectedText(0).isNullOrEmpty()) return false
        val e = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
        val end = e.selectionEnd
        if (e.selectionStart != end || end < expected.length || end > (e.text?.length ?: 0) ||
            e.text?.subSequence(end - expected.length, end)?.toString() != expected) return false
        ic.beginBatchEdit()
        try {
            // 先に削除しない。正確に確認した範囲を、1回の確定で置き換える。
            if (!ic.setComposingRegion(e.startOffset + end - expected.length, e.startOffset + end)) return false
            if (!ic.commitText(replacement, 1)) { ic.finishComposingText(); return false }
            habits.cut(expected.length)
            if (prefs.habits && !noLearn && !plainKeys && !pasting) habits.add(replacement, before(80).removeSuffix(replacement))
            expectedCaret = e.startOffset + end - expected.length + replacement.length
            lastEdit = SystemClock.uptimeMillis(); composed()
            return true
        } finally { ic.endBatchEdit() }
    }
    override fun previewCorrection(text: String) {
        val s = SpannableString(text)
        if (s.isNotEmpty()) s.setSpan(ForegroundColorSpan(if (Palette(this).dark) 0xFFFF9E9E.toInt() else 0xFFB91C1C.toInt()), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING)
        compose(s, null, -1)
    }
    override fun compose(text: CharSequence, focus: IntRange?, caret: Int) {
        lastEdit = SystemClock.uptimeMillis()
        val s = SpannableString(text)
        if (s.isNotEmpty()) s.setSpan(UnderlineSpan(), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING)
        if (focus != null && !focus.isEmpty()) s.setSpan(BackgroundColorSpan(0x553B82F6), focus.first, focus.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING)
        val ic = currentInputConnection ?: return
        val old = shown; val at = if (caret < 0) s.length else caret
        val origin = editStart()
        expectedCaret = if (origin >= 0) origin + at else -1
        // 途中の文字の始まりの位置。アプリから知らされた値を先に使う。書き込んだ直後は古い位置を返すアプリがあるので、書き込む前に調べる
        val from = if (caret < 0 && old != s.toString()) -1 else origin
        shown = s.toString(); shownAt = at
        if (from >= 0 && focus == null && plainShown && old == shown && old.isNotEmpty()) { ic.setSelection(from + at, from + at); return }  // カーソルを動かすだけ
        plainShown = focus == null
        ic.beginBatchEdit()
        ic.setComposingText(s, 1)
        if (caret >= 0 && from >= 0) ic.setSelection(from + caret, from + caret)
        ic.endBatchEdit()
        if (s.isEmpty()) composed()
    }
    // 画面に出している、打っている途中の文字と、その中のカーソルの位置
    private var shown = ""; private var shownAt = 0; private var plainShown = true
    /** 打っている途中のものを、入力欄には何も書かずに忘れる（送信などで、アプリが欄を空にしたとき） */
    /** 英単語の後の空白は、続けて日本語を打つなら要らない（hello は → helloは）。切り替えた後に自分で打った空白は残す */
    private fun joinJapanese() {
        if (!fromEnglish) return; fromEnglish = false
        if (plainKeys || secret || comp.active) return
        val b = before(2); if (b.length == 2 && b[1] == ' ' && (b[0] in 'a'..'z' || b[0] in 'A'..'Z' || b[0] in '0'..'9' || b[0] in "'’")) delete(1)
    }
    private fun forget() { textUndo = null; composed(); comp.reset(); en.reset() }
    /** 送信などで欄が空になっていたら、前の文字を書き戻さないように忘れる */
    private fun editorEmpty(): Boolean {
        val ic = currentInputConnection ?: return false
        return ic.getTextBeforeCursor(1, 0)?.isEmpty() == true && ic.getTextAfterCursor(1, 0)?.isEmpty() == true
    }
    private fun resetEnglishAfterSend() {
        textUndo = null; candidateEpoch++; expectedCaret = -1; later.removeCallbacks(again)
        later.removeCallbacks(settleSoon); habits.learn(); composed(); en.reset()
        kb?.let { if (it.layout == Layout.ENGLISH && it.shift != 2) it.shift = if (caps()) 1 else 0 }
    }
    private fun forgetIfEmptied(): Boolean {
        if (kb?.layout == Layout.ENGLISH) {
            if ((shown.isNotEmpty() || en.hasCommittedState) && editorEmpty()) { resetEnglishAfterSend(); return true }
            return false
        }
        if (shown.isEmpty() || SystemClock.uptimeMillis() - lastEdit < 300) return false
        if (editorEmpty()) { forget(); return true }
        return false
    }
    private fun finishComposing() { currentInputConnection?.finishComposingText(); composed() }
    private fun composed() { shown = ""; shownAt = 0; compFrom = -1 }
    override fun before(n: Int) = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString()?.substringAfterLast('\n') ?: ""
    private companion object {
        /** 文の終わりではない . で終わる、ドイツ語の略語 */
        val ABBR = Regex("(?i)(^|[\\s(])(bzw|ca|evtl|ggf|inkl|exkl|vgl|sog|bspw|max|min|mind|nr|dr|prof|str|tel|gem|abs|bzgl|zzgl|z\\. ?b|d\\. ?h|u\\. ?a|o\\. ?ä|i\\. ?d|v\\. ?a)\\. $")
        val MOVES = setOf("space", "back", "enter", "left", "right", "slideL", "slideR", "slideU", "slideD") }
}
