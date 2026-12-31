package app.mozckbd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchOverlapTest {
    @Test fun waitsForRepeatedOverlapAndExpiresWhenItStops() {
        val overlap = TouchOverlap()
        for (i in 0 until 15) assertFalse(overlap.record(i * 100L, i % 4 == 3))
        assertTrue(overlap.record(1500L, true))
        for (i in 16..22) assertTrue(overlap.record(i * 100L, false))
        assertFalse(overlap.record(2300L, false))
    }

    @Test fun sequentialContactsAndIsolatedOverlapsStayUnknown() {
        val overlap = TouchOverlap()
        repeat(150) { assertFalse(overlap.record(it * 100L, it % 20 == 0)) }
    }

    @Test fun breaksAndFieldChangesRequireFreshEvidence() {
        val overlap = TouchOverlap()
        repeat(16) { overlap.record(it * 100L, true) }
        assertFalse(overlap.record(5000L, true))
        repeat(15) { overlap.record(5100L + it * 100L, true) }
        overlap.clear()
        assertFalse(overlap.record(6600L, true))
    }

    @Test fun onlyUsesConfirmedOverlapDistancesWithEnoughSamples() {
        val profile = FlickProfile()
        fun direction(p: FlickProfile, overlap: Boolean, tune: Boolean = true) =
            p.direction(14f, 0f, 15f, true, tune, 5, overlap)
        repeat(24) {
            profile.typed(3f, 0f, 15f, 0, true, 5, 3f, overlap = true)
            profile.typed(19f, 0f, 15f, 3, true, 5, 19f, overlap = true)
        }
        assertEquals(0, direction(profile, overlap = true))
        profile.confirmed()
        val restored = FlickProfile(profile.save())
        assertEquals(3, direction(restored, overlap = true))
        assertEquals(0, direction(restored, overlap = false))
        assertEquals(0, direction(restored, overlap = true, tune = false))
    }

    @Test fun usesEstablishedDistancesUntilTheOverlapDistanceIsTrained() {
        val profile = FlickProfile()
        repeat(24) {
            profile.typed(3f, 0f, 15f, 0, true, 5, 3f)
            profile.typed(19f, 0f, 15f, 3, true, 5, 19f)
            profile.typed(9f, 0f, 15f, 0, true, 5, 9f, overlap = true)
        }
        profile.confirmed()
        assertEquals(3, profile.direction(14f, 0f, 15f, true, true, 5, overlap = true))
    }
}
