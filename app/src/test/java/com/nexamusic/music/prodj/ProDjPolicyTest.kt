package com.nexamusic.music.prodj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProDjPolicyTest {
    @Test fun rejectsUncertainTempo() {
        assertNull(ProDjTempoPolicy.allowedRatio(100.0, 104.0, 0.5))
    }

    @Test fun acceptsSmallConfidentTempoChange() {
        assertEquals(1.04, ProDjTempoPolicy.allowedRatio(100.0, 104.0, 0.9)!!, 0.0001)
    }

    @Test fun rejectsLargeTempoChange() {
        assertNull(ProDjTempoPolicy.allowedRatio(100.0, 115.0, 0.95))
    }
}
