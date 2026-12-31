package local.tingyu.player.lyrics

import org.junit.Assert.*
import org.junit.Test
import local.tingyu.player.db.TrackEntity
import local.tingyu.player.metadata.localMatches

class LyricsImportTest {
    @Test fun rejectUnrenderableLinesAndExcessiveTimestampExpansion() {
        val oversized = "字".repeat(80_000)
        assertNull(LyricsImport.preview("[00:01]$oversized", fromFile = true))
        assertTrue(LyricsParser.parse("字\n".repeat(100_000)).lines.isEmpty())
        val repeated = (1..100).joinToString("") { "[$it:00]" } + "文".repeat(2000)
        assertNull(LyricsImport.preview("$repeated\n".repeat(20), fromFile = true))
        val normal = LyricsImport.preview("[00:01][00:30]甲\n[00:01]乙", fromFile = true)!!
        assertEquals(listOf(1000L,30000L),normal.lines.map { it.ms })
        assertEquals("乙",normal.lines.first().translation)
    }

    @Test fun usableMatchesAreRankedBeforeLimitingResults() {
        fun song(id: String, title: String, artist: String = "甲") =
            TrackEntity(id,null,title,artist,null,null,null,title,180000,null,"ready")
        val target = song("target","夜色 (Live)")
        val tracks = List(25) { song("missing$it","夜色") } +
            List(24) { song("other$it","夜色","乙") } +
            listOf(song("studio","夜色"),song("live","夜色 (Live)"),target)
        val matches = localMatches(tracks,target,"夜色") { !it.trackId.startsWith("missing") }
        assertEquals(20, matches.size)
        assertEquals(listOf("live","studio"),matches.take(2).map { it.trackId })
        assertFalse(target in matches)
        val album = target.copy(album="演唱会")
        val sameAlbum = song("concert","另一首").copy(album="演唱会")
        val covers = localMatches(tracks + sameAlbum,album,"",cover = true) { true }
        assertEquals(sameAlbum,covers.first())
    }

    @Test fun recognizesSongSharesWithoutSavingLinksAsLyrics() {
        val link = "https://music.163.com/#/song?id=65927"
        assertEquals("65927", LyricsImport.songId(link))
        assertEquals("65927", LyricsImport.songId("分享歌曲 https://music.163.com/song?userid=42&id=65927&x=3"))
        assertEquals("65927", LyricsImport.songId("https://y.music.163.com/m/song?id=65927"))
        for (bad in listOf("https://other.test/song?id=65927", "https://music.163.com/album?id=65927",
            "https://music.163.com/song?id=12abc", "https://music.163.com/song?userid=65927")) {
            assertNull(LyricsImport.songId(bad))
            assertNull(LyricsImport.preview(bad))
        }
        for (bad in listOf(link, "[ar:测试]", "[00:03]", "  ", "<!doctype html><html>错误</html>",
            "a\u0000b", "abc".repeat(100000))) assertNull(LyricsImport.preview(bad))
    }

    @Test fun retainsTimingAndShowsVersionMismatch() {
        val text = "[00:01.20]甲\n[00:01.20]A\n[03:20]乙"
        val preview = LyricsImport.preview(text)!!
        assertEquals("A",preview.lines.first().translation)
        assertEquals(1200L,preview.lines.first().ms)
        assertTrue(preview.exceeds(180000L))
        assertFalse(preview.exceeds(210000L))
        assertFalse(preview.exceeds(null))
        assertFalse(LyricsImport.preview("甲\n乙")!!.timed)
        assertEquals("测试",LyricsImport.decode("测试".toByteArray(charset("GB18030"))))
    }

    @Test fun alignUsesAbsolutePlaybackTimeAndRejectsOutOfRangeOffsets() {
        assertEquals(-14500L, alignmentOffset(5500,20000))
        assertEquals(14500L, alignmentOffset(20000,5500))
        assertEquals(60000L,alignmentOffset(60000,0))
        assertNull(alignmentOffset(70000,1))
        assertNull(alignmentOffset(0,60001))
    }
}
