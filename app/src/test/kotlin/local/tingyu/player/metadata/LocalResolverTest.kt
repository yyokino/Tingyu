package local.tingyu.player.metadata

import org.junit.Assert.*
import org.junit.Test

class LocalResolverTest {
    @Test fun malformedVersionLabelsAvoidExcessiveRescanning() {
        val title = "（".repeat(128) + "版".repeat(128)
        val input = object : CharSequence by title {
            var reads = 0
            override fun get(index: Int): Char {
                check(++reads <= 500_000) { "未闭合版本标签出现大量重复读取" }
                return title[index]
            }
        }
        assertFalse(FilenameParser.version.containsMatchIn(input))
        assertEquals("Live 2026",FilenameParser.version.find("歌名（Live 2026）")!!.groupValues[1])
        assertEquals("歌名[原唱]",FilenameParser.version.replace("歌名[原唱](现场版)",""))
    }

    @Test fun oversizedTagsFallBackToFilenameWhileKeepingOtherFields() {
        val huge = "甲".repeat(500_000)
        val result = LocalResolver.resolve(FileFacts("夜色.flac",huge,"乙",huge,lyrics = "丙"))
        assertEquals("夜色", result.title)
        assertEquals("乙", result.artist)
        assertNull(result.album)
        assertEquals("内嵌",result.fields.getValue(Field.Lyrics).source)
    }

    @Test fun tagWins() {
        val a = FileFacts("甲 - 乙.flac", title = "甲", artist = "乙")
        assertEquals("甲", LocalResolver.resolve(a).title)
        assertEquals("丙", LocalResolver.resolve(a, listOf(FieldChoice(Field.Title, SourceRef("丙"), 2))).title)
        assertEquals("七里香", FilenameParser.parse("周杰伦-七里香.flac").first().title)
        assertEquals("稻香", LocalResolver.resolve(FileFacts("01. 稻香.flac")).title)
        assertEquals("稻香", LocalResolver.resolve(FileFacts("稻香.flac")).title)
    }
    @Test fun ambiguousName() {
        val file = LocalResolver.resolve(FileFacts("00123.flac"))
        assertNull(file.artist)
        assertEquals("00123", file.title)
        assertEquals(listOf("周杰伦","晴天"), FilenameParser.parse("晴天 - 周杰伦.flac").map { it.title })
        val live = LocalResolver.resolve(FileFacts("What (Live) - 歌手.flac", "kuwo","kuwo","kuwo"))
        assertTrue(live.title.contains("Live"))
        assertEquals("歌手", live.artist)
        assertNull(live.album)
        assertFalse(SidecarAccess.belongs("cover.jpg", "甲.flac", false))
        assertTrue(SidecarAccess.belongs("甲.LRC", "甲.flac", false))
    }

    @Test fun unresolvedPairKeepsOriginalUntilConfirmed() {
        val result = LocalResolver.resolve(FileFacts("夜诉 - 花粥.mp3",artist = "??"))
        assertEquals("夜诉 - 花粥",result.title)
        assertNull(result.artist)
        assertEquals("夜诉",result.candidates.last().title)
        assertEquals("花粥",result.candidates.last().artist)
        val evidence = LocalResolver.resolve(FileFacts("夜诉 - 花粥.mp3",artist = "花粥"))
        assertEquals("夜诉",evidence.title)
    }
}
