package app.mozckbd

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccuracyPrefsTest {
    @Test fun migratesOldPredictionLevelsAndBoundsNewControls() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        p.sp.edit().clear().commit()
        assertEquals(3, p.keyPower); assertEquals(10, p.ahead); assertEquals(5, p.flickSensitivity)
        p.sp.edit().putInt("keyPower", 3).putInt("ahead", 3).commit()
        assertEquals(5, p.keyPower); assertEquals("前の強さは引き継がない", 10, p.ahead)
        p.sp.edit().putInt("aheadLevel", 0).commit(); assertEquals("出さない設定は引き継ぐ", 0, p.ahead)
        p.keyPower = 10; p.ahead = 9; p.flickSensitivity = 10
        val reopened = Prefs(RuntimeEnvironment.getApplication())
        assertEquals(10, reopened.keyPower); assertEquals(9, reopened.ahead); assertEquals(10, reopened.flickSensitivity)
        p.keyPower = 100; p.ahead = -10; p.flickSensitivity = 0
        assertEquals(10, p.keyPower); assertEquals(0, p.ahead); assertEquals(1, p.flickSensitivity)
    }
    @Test fun groupedCountersAndResetDoNotRestoreOldBuffer() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        p.sp.edit().clear().commit()
        assertTrue(p.inputStats)
        p.addCounters(InputCounters(keys = 10, deletes = 1), p.statsGen, "both.kana")
        p.addCounters(InputCounters(keys = 5, contextFixes = 1), p.statsGen, "right.english")
        assertEquals(15L, p.counters().keys)
        assertEquals(10L, p.counters("both.kana").keys)
        assertEquals(1L, p.counters("right.english").contextFixes)
        p.addPractice("ja", PracticeScore(10, 1, 1))
        assertEquals(PracticeScore(10, 1, 1), p.practice("ja"))
        val old = p.statsGen
        p.clearCounters()
        p.addCounters(InputCounters(keys = 100), old, "both.kana")
        assertEquals(InputCounters(), p.counters())
        assertEquals(InputCounters(), p.counters("both.kana"))
        assertEquals(PracticeScore(), p.practice("ja"))
        p.inputStats = false
        p.addCounters(InputCounters(keys = 100), p.statsGen, "both.kana")
        p.addPractice("ja", PracticeScore(10, 1, 1))
        assertEquals(InputCounters(), p.counters())
        assertEquals(PracticeScore(), p.practice("ja"))
    }

    @Test fun qualityTotalsAreVersionedAndResetWithStats() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        p.sp.edit().clear().commit()
        val g = p.statsGen
        p.addQuality(109, "ja", TypingQuality(keys=20, shown=12, picked=4), g)
        p.addQuality(109, "de", TypingQuality(keys=10, shown=6, picked=2), g)
        p.addQuality(110, "ja", TypingQuality(keys=11, deletes=2), g)
        assertEquals(listOf(110,109), p.qualityVersions)
        assertEquals(4L, p.quality(109,"ja").picked)
        assertEquals(2L, p.quality(109,"de").picked)
        assertEquals(2L, p.quality(110,"ja").deletes)
        p.clearCounters()
        p.addQuality(109,"ja",TypingQuality(keys=100),g)
        assertTrue(p.qualityVersions.isEmpty())
    }

    @Test fun handTuningIsSeparateAndCanResetWithoutClearingFlickOffsets() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        p.sp.edit().clear().commit()
        p.hand = "right"
        repeat(24) { p.observeContext(false) }
        assertEquals(1, p.contextTuner("right").level)
        assertEquals(2, p.contextTuner("left").level)
        p.quiet = true
        repeat(24) { p.observeContext(false) }
        assertEquals(1, p.contextTuner("right").level)
        p.quiet = false
        val f = FlickProfile()
        repeat(24) { f.typed(20f,-100f,15f,2); f.confirmed() }
        repeat(24) { f.typed(80f,-75f,15f,2,true); f.deleted() }
        p.saveFlick("right", f.save())
        assertEquals(24, FlickProfile(p.flick("right")).sampleCount())
        p.resetTuning()
        assertEquals(2,p.contextTuner("right").level)
        assertEquals(2,FlickProfile(p.flick("right")).tuner.level)
        assertEquals(24,FlickProfile(p.flick("right")).sampleCount())
    }
}
