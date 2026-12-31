package local.tingyu.player.lyrics

import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    @Test fun offsetRoundTrip() {
        val t = LyricsParser.parse("[00:10.00]甲\n[00:12.00]<00:12.00>乙<00:12.50>丙")
        assertEquals(-1, t.frame(9499,500).index)
        assertEquals(0, t.frame(9500,500).index)
        assertEquals(9500L, seekMs(10000,500,20000))
        assertEquals(0L, seekMs(100,500,20000))
        assertEquals(20000L, seekMs(20000,-500,20000))
        assertEquals(1, t.frame(12499,0).highlight)
        assertEquals(2, t.frame(12500,0).highlight)
        assertNull(LyricsParser.parse("甲").lines.single().ms)
        assertTrue(LyricsParser.parse(null).lines.isEmpty())
    }
    @Test fun missingTranslation() {
        val t = LyricsParser.parse("[00:01]甲\n[00:02]乙\n[00:02]B")
        assertNull(t.lines.first().translation)
        assertEquals("B", t.lines.last().translation)
        assertEquals(0, t.frame(1000,0).index)
    }
}
