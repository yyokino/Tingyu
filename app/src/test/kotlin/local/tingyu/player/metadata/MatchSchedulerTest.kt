package local.tingyu.player.metadata

import org.junit.Assert.*
import org.junit.Test

class MatchSchedulerTest {
    @Test fun queriesRejectAudioFilenamesEvenWhenTheArtistFollows() {
        for (text in listOf("会议.ogg", "录音.OPUS", "私有.aac", "录音.FLAC  ", "录音.mp3 歌手")) {
            assertNull(text,MatchQuery.safe(text,null))
            assertNull(text,MatchQuery.safe("歌曲",text))
        }
        assertEquals("歌名.mp3mix",MatchQuery.safe("歌名.mp3mix",null)?.title)
    }

    @Test fun onlyMissing() {
        val missing = setOf(Field.Lyrics)
        assertEquals(missing,missingFields(true,Field.entries.toSet(),missing,emptySet()))
        assertTrue(missingFields(false,missing,missing,emptySet()).isEmpty())
        assertTrue(missingFields(true,missing,emptySet(),emptySet()).isEmpty())
        assertTrue(missingFields(true,missing,missing,missing).isEmpty())
        assertNull(MatchQuery.safe("content://downloads/1",null))
        assertNull(MatchQuery.safe("C:\\Music\\song.flac",null))
        assertNull(MatchQuery.safe("a".repeat(64),null))
        assertEquals("歌名",MatchQuery.safe("歌名",null)?.title)
    }
}
