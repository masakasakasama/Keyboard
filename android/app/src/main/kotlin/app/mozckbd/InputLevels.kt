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

    // Beam幅はネイティブ側の既存上限。探索深さだけ最大6までに制限。
    fun japaneseDepth(level: Int) = when {
        level <= 2 -> 1
        level <= 4 -> 2
        level <= 6 -> 3
        level <= 8 -> 4
        level == 9 -> 5
        else -> 6
    }
    fun englishDepth(level: Int) = japaneseDepth(level).coerceAtMost(5)
    fun englishBranches(level: Int) = when (level.coerceIn(0, 10)) {
        in 0..2 -> 0
        3, 4 -> 2
        5 -> 3
        6, 7 -> 4
        8, 9 -> 5
        else -> 6
    }
    /** 長い候補の前に残す短い候補。レベル5は従来どおり2件。 */
    fun firstShort(level: Int) = when {
        level <= 3 -> 3
        level <= 7 -> 2
        else -> 1
    }
    fun shortStep(level: Int) = if (level <= 4) 2 else 1
    fun composingDepth(level: Int) = when {
        level <= 5 -> 2
        level <= 7 -> 3
        level <= 9 -> 4
        else -> 5
    }
    fun composingShort(level: Int) = if (level < 8) 1 else 2
    fun composingLong(level: Int) = (level - 3).coerceIn(2, 6)
}
