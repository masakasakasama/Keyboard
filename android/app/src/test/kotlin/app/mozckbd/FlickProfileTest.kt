package app.mozckbd

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class FlickProfileTest {
    private fun vector(a: Double): Pair<Float, Float> {
        val rad = Math.toRadians(a)
        return (100 * cos(rad)).toFloat() to (100 * sin(rad)).toFloat()
    }
    private fun train(f: FlickProfile, a: Double, n: Int) {
        val (x, y) = vector(a)
        repeat(n) { f.typed(x, y, 15f, FlickProfile.baseline(x, y, 15f)); f.confirmed() }
    }

    @Test fun noChangeBeforeTrainingOrWhenDisabled() {
        val f = FlickProfile()
        for (a in -179..179) {
            val (x, y) = vector(a.toDouble())
            assertEquals(FlickProfile.baseline(x, y, 15f), f.direction(x, y, 15f, true))
        }
        train(f, -65.0, 40)
        assertEquals(3, f.direction(80f, -70f, 15f, false))
        assertEquals(0, f.direction(3f, -3f, 15f, true))
    }

    @Test fun learnsBoundaryOnlyAndPersists() {
        val f = FlickProfile()
        train(f, -65.0, 40)
        assertEquals(2, f.direction(80f, -75f, 15f, true))
        assertEquals(3, f.direction(100f, -10f, 15f, true))
        val copy = FlickProfile(f.save())
        assertEquals(2, copy.direction(80f, -75f, 15f, true))
    }

    @Test fun discardedAndDeletedSamplesDoNotLearn() {
        val f = FlickProfile()
        val (x, y) = vector(-65.0)
        repeat(30) { f.typed(x, y, 15f, 2); f.deleted(); f.confirmed() }
        repeat(30) { f.typed(x, y, 15f, 2) }
        f.discard(); f.confirmed()
        assertEquals(0, f.sampleCount())
        assertEquals(0, FlickProfile("bad;NaN,NaN").sampleCount())
    }

    @Test fun statisticsAreCountsNotErrorRate() {
        val c = InputCounters(10, 2, 1, 0) + InputCounters(5, 1, 2, 1)
        assertEquals(15L, c.keys)
        assertEquals(3L, c.deletes)
        assertTrue(c.summary().contains("20.0回"))
        assertTrue(InputCounters().summary().contains("未計測"))
    }
}
