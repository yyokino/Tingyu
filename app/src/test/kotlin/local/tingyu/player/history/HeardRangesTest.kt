package local.tingyu.player.history

import org.junit.Assert.assertEquals
import org.junit.Test

class HeardRangesTest {
    @Test fun uniqueCoverage() {
        val heard = mutableListOf(HeardRange(0, 99_000))
        assertEquals(99_000L, HeardRanges.coveredMs(heard))
        heard += HeardRange(0, 20_000)
        assertEquals(99_000L, HeardRanges.coveredMs(heard))
        heard += HeardRange(99_000, 100_000)
        assertEquals(100_000L, HeardRanges.coveredMs(heard.reversed()))
        assertEquals(10L, HeardRanges.coveredMs(listOf(HeardRange(20, 25), HeardRange(0, 5))))
    }
}
