package app.mozckbd

/** 従来の小・中・大を2・3・5に対応させる。6以上は明示的に選んだときだけ強くする。 */
object InputLevels {
    const val DEFAULT_PREDICTION = 3
    const val DEFAULT_FLICK = 5
    fun legacy(value: Int) = when (value.coerceIn(0, 3)) {
        0 -> 0; 1 -> 2; 2 -> 3; else -> 5
    }
    fun prediction(level: Int) = level.coerceIn(0, 10)
    fun flick(level: Int) = level.coerceIn(1, 10)
    /** 高いほど短い動きでフリックになる。5=従来と同じ15dp。 */
    fun flickDp(level: Int) = intArrayOf(26, 23, 20, 17, 15, 13, 11, 9, 7, 5)[flick(level) - 1]

    // 予測変換の強さ（1〜10）。強くしても文を長く作らず、目当ての言葉が上に来るようにする。
    //  1〜3 辞書が中心 / 4〜5 打ち間違いの直しと、本人がよく書く続き / 6〜8 直しと個人学習を強く / 9〜10 広く探し、前の文章に合う順に並べる
    // 変換エンジン側の段は native/kbd_bridge.cc の Level にある
    const val DEFAULT_POWER = 10
    /** 本人がよく書く続きを出すか */
    fun own(level: Int) = level >= 4
    /** 打っている途中の候補も、本人がよく書く続きを先にするか */
    fun ownFirst(level: Int) = level >= 6
    /** 何回書いたら「よく書く」とみなすか（打っている途中の並び） */
    fun ownTimes(level: Int) = if (level >= 7) 1 else 2
    /** 消すキーを押し続けたとき、次の1字を消すまでの間。だんだん速くする */
    fun eraseMs(n: Int) = maxOf(22L, 55L - n.coerceAtMost(40) * 3 / 2)
    /** 英語の候補の数 */
    fun english(level: Int) = if (level >= 9) 16 else 10
}
