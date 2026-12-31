package local.tingyu.player.lyrics

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class JyutpingTest {
    private val dictionary by lazy { Jyutping(File("src/main/assets/jyutping.tsv").bufferedReader()) }

    @Test fun oneReadingPerLineInEitherScript() {
        assertEquals("nei hou sai gaai", dictionary.reading("你好世界"))
        assertEquals("ming tin wui gang hou", dictionary.reading("明天会更好"))
        assertEquals("ming tin wui gang hou", dictionary.reading("明天會更好"))
        assertEquals("ngo dei hai dou", dictionary.reading("我哋喺度"))
        assertEquals("ngo oi nei", dictionary.reading("我爱你"))
    }

    @Test fun contextDisambiguatesCommonWords() {
        assertEquals("jam ngok faai lok", dictionary.reading("音乐快乐"))
        assertEquals("jam ngok faai lok", dictionary.reading("音樂快樂"))
        assertEquals("zoeng daai coeng je", dictionary.reading("长大长夜"))
        assertEquals("cung loi zung jiu", dictionary.reading("重來重要"))
        assertEquals("ngan hong haang lou", dictionary.reading("银行行路"))
    }

    @Test fun noDuplicateEnglishAndNoLostPunctuation() {
        assertNull(dictionary.reading("Hello world 2026!"))
        assertEquals("Hello nei hou，OK 2!", dictionary.reading("Hello你好，OK 2!"))
        assertEquals("nei 🌙 hou", dictionary.reading("你🌙好"))
        assertNull(dictionary.reading("  "))
    }

    @Test fun versionOverridesTextAndFileName() {
        val spoken = LyricsParser.parse("我哋喺度")
        val generic = LyricsParser.parse("你好世界")
        assertTrue(isCantonese("测试（粵語版）", null, generic))
        assertTrue(isCantonese("测试", "Test (Cantonese).flac", generic))
        assertFalse(isCantonese("测试（国语）", "测试（粤语）", spoken))
        assertFalse(isCantonese("测试 (Mandarin)", null, spoken))
        assertTrue(isCantonese("测试", null, spoken))
        assertFalse(isCantonese("测试", null, generic))
        assertFalse(isCantonese("测试", null, LyricsParser.parse("[00:00]你好\n[00:00]我哋喺度")))
    }

    @Test fun recognizeCommonFileAndLyricVersionLabels() {
        val basic = LyricsParser.parse("你好世界")
        assertTrue(isCantonese("测试", "测试_Cantonese.flac", basic))
        assertTrue(isCantonese("测试", null, basic, album = "粵語精選"))
        assertTrue(isCantonese("测试", null, basic, folder = "Music/粤语/"))
        assertFalse(isCantonese("测试（国）", null, basic, folder = "Music/粤语/"))
        assertTrue(isCantonese("测试", null, LyricsParser.parse("[00:00]测试（粤语版）\n[00:02]你好世界")))
        assertFalse(isCantonese("测试", null, LyricsParser.parse("一起学习粤语")))
        assertFalse(isCantonese("测试", null, LyricsParser.parse("这是繁體歌詞")))
    }
}
