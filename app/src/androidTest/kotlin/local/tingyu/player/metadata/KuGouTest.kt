package local.tingyu.player.metadata

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import local.tingyu.player.db.SettingEntity
import local.tingyu.player.library.ScanReason
import local.tingyu.player.lyrics.LyricsParser
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class KuGouTest {
    @Test fun mixedSourcesWithLegacyOptInAndManualOverride() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val file = db.library().observeFiles().first().single { it.bytes == 13307719L }
        val id = file.trackId
        val song = CloudSong("65193","What a Wonderful World (2007 Live)","陈奕迅","现场",164306)
        val other = song.copy(id = "A".repeat(32),channel = CloudChannel.KuGou)
        var searches = 0
        val primary = object : SongSource {
            override suspend fun search(words: String) = listOf(song)
            override suspend fun detail(id: Long) = song
            override suspend fun lyrics(id: String): ByteArray? = null
            override suspend fun cover(song: CloudSong) = byteArrayOf(9)
        }
        val secondary = object : CloudSource {
            override suspend fun search(words: String): List<CloudSong> {
                searches++
                return listOf(other.copy(id = "B".repeat(32),duration = 89000),other)
            }
            override suspend fun lyrics(id: String) = "[00:02]测试".toByteArray()
            override suspend fun cover(song: CloudSong) = byteArrayOf(7)
        }
        val cloud = CloudMatch(db,app.assets,primary,secondary)
        db.settings().put(SettingEntity("neteaseAuto","previous-version",true))
        assertEquals(setOf(Field.Cover),cloud.fill(id))
        assertEquals(0,searches)
        assertEquals(listOf(song),cloud.lookup("https://music.163.com/song?id=65193"))
        assertEquals(0,searches)
        cloud.toggle(true)
        assertEquals(setOf(Field.Lyrics),cloud.fill(id))
        assertEquals(other.id,db.metadata().choices(id).single { it.field == "lyrics" }.sourceRef)
        val updated = db.metadata().file(id)!!
        assertArrayEquals(byteArrayOf(9),app.metadata.observe(updated,Field.Cover).first())
        assertEquals("酷狗",updated.source(Field.Lyrics))
        val draft = cloud.preview(updated,other)
        assertEquals(setOf(Field.Lyrics,Field.Cover),draft.assets.keys)
        assertArrayEquals(byteArrayOf(7),draft.assets[Field.Cover])
        app.choices.choose(id,Field.Lyrics,SourceRef("手选"))
        assertTrue(cloud.apply(draft,setOf(Field.Lyrics)).isEmpty())
        assertTrue(cloud.fill(id).isEmpty())
        assertEquals(1,searches)
        assertEquals("手选",app.metadata.observe(db.metadata().file(id)!!,Field.Lyrics).first()!!.decodeToString())
    }

    @Test fun wrappedSearchAndTimedText() = runBlocking {
        val hash = "1234567890ABCDEF1234567890ABCDEF"
        val song = """{"filename":"周杰伦 - 瓦解 (Live)","singername":"周杰伦","duration":217,"hash":"$hash",
            "trans_param":{"union_cover":"http://imge.kugou.com/stdmusic/{size}/20250407/20250407171310989593.jpg"}}"""
        val content = android.util.Base64.encodeToString("[00:01.20]测试".toByteArray(),android.util.Base64.NO_WRAP)
        val channel = KuGou { url ->
            when {
                url.startsWith("https://mobileservice.kugou.com/") ->
                    """<!--KG_TAG_RES_START-->{"status":1,"data":{"info":[$song,$song,{"hash":"&bad"}]}}<!--KG_TAG_RES_END-->"""
                url.startsWith("https://krcs.kugou.com/") && url.contains("hash=$hash") ->
                    """{"status":200,"candidates":[{"id":"1"},{"id":"2","accesskey":"bad"},{"id":"42","accesskey":"abc"}]}"""
                url.contains("id=2&accesskey=bad") -> """{"status":0}"""
                url.startsWith("https://lyrics.kugou.com/") && url.contains("id=42&accesskey=abc&fmt=lrc") ->
                    """{"status":200,"fmt":"lrc","content":"$content"}"""
                else -> error("Unexpected endpoint")
            }
        }
        val result = channel.search("瓦解 周杰伦").single()
        assertEquals("https://imge.kugou.com/stdmusic/800/20250407/20250407171310989593.jpg",result.picture)
        assertTrue(SongIdentity("瓦解 (Live)","周杰伦",217133).exact(result))
        assertEquals("[00:01.20]测试",channel.lyrics(result.id)!!.decodeToString())
        assertTrue(runCatching { channel.lyrics("&hash=invalid") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun rejectNonLyricsAndIgnoreInvalidCandidates() = runBlocking {
        val hash = "1234567890ABCDEF1234567890ABCDEF"
        val channel = KuGou { url ->
            if (url.contains("/search?")) """{"status":200,"candidates":[{"id":"42","accesskey":"abc"}]}"""
            else """{"status":200,"fmt":"lrc","content":"PGh0bWw+"}"""
        }
        assertNull(channel.lyrics(hash))
    }

    @Test fun addCoverToExistingLyricsWithoutReplacingThem() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveKuGou") == "true")
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val original = db.library().observeFiles().first().single { it.bytes == 25247977L }
        val id = original.trackId
        val identity = db.library().track(id)!!.identity()
        val song = identity.automatic(KuGou().search(identity.keywords()))!!
        // 模拟 0.4.3 手动匹配时仅写入歌词。
        val draft = app.cloud.preview(original,song.copy(picture = null))
        assertEquals(setOf(Field.Lyrics),app.cloud.apply(draft,setOf(Field.Lyrics)))
        val old = db.metadata().choices(id).single()
        assertTrue(old.manual)
        app.cloud.toggle(true)
        assertEquals(setOf(Field.Cover),app.cloud.fill(id))
        val choices = db.metadata().choices(id)
        assertEquals(old,choices.single { it.field == "lyrics" })
        val cover = choices.single { it.field == "cover" }
        assertEquals("kugou",cover.source)
        assertEquals(old.sourceRef,cover.sourceRef)
        assertFalse(cover.manual)
        assertTrue(app.cloud.fill(id).isEmpty())
        app.assets.clear(CacheKind.Cover)
        assertEquals(setOf(Field.Cover),app.cloud.fill(id))
        assertEquals(old,db.metadata().choices(id).single { it.field == "lyrics" })
    }

    @Test fun liveSampleFallbackRescanAndRestore() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveKuGou") == "true")
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val original = db.library().observeFiles().first().single { it.bytes == 25247977L }
        val id = original.trackId
        val track = db.library().track(id)!!
        assertEquals("瓦解 (Live)",track.title)
        assertEquals("周杰伦",track.artist)
        assertTrue(app.cloud.fill(id).isEmpty())
        app.cloud.toggle(true)
        assertEquals(setOf(Field.Lyrics,Field.Cover),app.cloud.fill(id))
        app.cloud.toggle(false)
        app.scanner.scan(ScanReason.Refresh).last()
        val file = db.metadata().file(id)!!
        assertEquals("酷狗",file.source(Field.Lyrics))
        val reader = MetadataRepository(app,db,AssetCache(app,db))
        assertEquals("酷狗",file.source(Field.Cover))
        val cover = reader.observe(file,Field.Cover).first()!!
        val image = BitmapFactory.decodeByteArray(cover,0,cover.size)
        assertEquals(800,image.width)
        assertEquals(800,image.height)
        val bytes = reader.observe(file,Field.Lyrics).first()!!
        val timeline = LyricsParser.parse(bytes.decodeToString())
        assertTrue(timeline.timed && timeline.lines.size > 15)
        assertTrue(timeline.lines.last().ms!! in 180000..217500)
        app.assets.clear(CacheKind.Lyrics)
        assertNull(reader.observe(file,Field.Lyrics).first())
        assertArrayEquals(cover,reader.observe(file,Field.Cover).first())
        app.cloud.toggle(true)
        assertTrue(Field.Lyrics in app.cloud.fill(id))
        assertArrayEquals(bytes,reader.observe(file,Field.Lyrics).first())
    }
}
