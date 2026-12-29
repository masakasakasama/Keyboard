package app.mozckbd

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AccuracyTunerTest {
    @Test fun actualCharacterErrorRate() {
        assertEquals(PracticeScore(5, 0, 1), PracticeScore.measure("hello", "hello"))
        assertEquals(PracticeScore(5, 1, 1), PracticeScore.measure("hello", "helo"))
        assertEquals(PracticeScore(5, 1, 1), PracticeScore.measure("hello", "helloo"))
        assertEquals(PracticeScore(5, 1, 1), PracticeScore.measure("hello", "jello"))
        assertEquals(PracticeScore(2, 1, 1), PracticeScore.measure("日本", "日"))
        assertEquals(PracticeScore(2, 1, 1), PracticeScore.measure("a😀", "a"))
        assertNull(PracticeScore.measure("", "hello"))
        assertNull(PracticeScore.measure("a", "x".repeat(257)))
    }
    @Test fun aggregateScoresAndCounters() {
        assertEquals(PracticeScore(15, 2, 2), PracticeScore(10, 1, 1) + PracticeScore(5, 1, 1))
        val a = InputCounters(keys = 10, contextFixes = 3, contextUndo = 1, flicks = 2)
        val b = InputCounters(keys = 8, contextFixes = 1, flicks = 4)
        assertEquals(18L, (a+b).keys)
        assertEquals(4L, (a+b).contextFixes)
        assertEquals(1L, (a+b).contextUndo)
        assertEquals(6L, (a+b).flicks)
        assertEquals(a, InputCounters.from { a.values()[it] })
    }
    @Test fun tuneOnlyAfterWindowAndRecoverSlowly() {
        val t = DecisionTuner()
        repeat(23) { t.observe(false) }; assertEquals(2,t.level)
        t.observe(true); assertEquals(1,t.level)
        repeat(24) { t.observe(false) }; assertEquals(0,t.level)
        repeat(24) { t.observe(false) }; assertEquals(0,t.level)
        repeat(24) { t.observe(true) }; assertEquals(1,t.level)
        repeat(24) { t.observe(true) }; assertEquals(2,t.level)
        assertEquals(4,t.changes)
    }
    @Test fun tunerPersistsAndRejectsBadState() {
        val t = DecisionTuner()
        repeat(24) { t.observe(false) }
        repeat(8) { t.observe(it != 0) }
        val copy = DecisionTuner(t.save())
        assertEquals(t.save(),copy.save())
        assertEquals(2,DecisionTuner("11,9,3,4").level)
        assertEquals(2,DecisionTuner("1,2,3,4").level)
        assertEquals(1.5,copy.contextMargin,0.0)
    }
    @Test fun flickFeedbackOnlyChangedAndConfirmedOrDeleted() {
        val f = FlickProfile()
        repeat(40) { f.typed(42f,-91f,15f,2,true); f.confirmed() }
        assertEquals(0,f.tuner.observed)
        // The baseline is right, adaptive chooses up at the boundary.
        repeat(8) { f.typed(80f,-75f,15f,2,true); f.discard() }
        assertEquals(0,f.tuner.observed)
        repeat(24) {
            f.typed(80f,-75f,15f,2,true)
            assertTrue(f.deleted())
        }
        assertEquals(1, f.tuner.level)
        assertEquals(1, FlickProfile(f.save()).tuner.level)
        assertEquals(40, FlickProfile(f.save()).sampleCount())
        repeat(24) { f.typed(80f,-75f,15f,2,true); f.confirmed() }
        assertEquals(2,f.tuner.level)
    }
}
