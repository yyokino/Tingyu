package local.tingyu.player.metadata

import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.BitmapFactory
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import local.tingyu.player.library.ScanReason
import local.tingyu.player.lyrics.LyricsParser
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class NetEaseTest {
    @Test fun automaticOnlyFillsMissingAndIgnoresLateResults() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val file = db.library().observeFiles().first().single { it.bytes == 13307719L }
        val id = file.trackId
        val song = CloudSong("65193","What a Wonderful World (2007 Live)","陈奕迅","现场",164306)
        var calls = 0
        var onCover: suspend () -> Unit = {}
        val cloud = CloudMatch(db,app.assets,object : SongSource {
            override suspend fun search(words: String) = listOf(song)
            override suspend fun detail(id: Long) = song
            override suspend fun lyrics(id: String): ByteArray { calls++; return "[00:01]测试".toByteArray() }
            override suspend fun cover(song: CloudSong): ByteArray { onCover(); return byteArrayOf(5) }
        })
        app.choices.choose(id,Field.Lyrics,SourceRef("本地手选"))
        cloud.toggle(true)
        onCover = { cloud.toggle(false) }
        assertTrue(cloud.fill(id).isEmpty())
        assertEquals(0,calls)
        onCover = {}
        cloud.toggle(true)
        assertEquals(setOf(Field.Cover),cloud.fill(id))
        assertEquals("本地手选",app.metadata.observe(file,Field.Lyrics).first()!!.decodeToString())
        val draft = cloud.preview(file,song)
        app.choices.choose(id,Field.Lyrics,SourceRef("新选择"))
        assertTrue(cloud.apply(draft,setOf(Field.Lyrics)).isEmpty())
        app.assets.clear(CacheKind.Cover)
        assertTrue(cloud.apply(draft,setOf(Field.Cover)).isEmpty())
        assertEquals("新选择",app.metadata.observe(file,Field.Lyrics).first()!!.decodeToString())
    }

    @Test fun sampleOnlineThenCached() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveNetEase") == "true")
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val original = db.library().observeFiles().first().single { it.bytes == 13307719L }
        val id = original.trackId
        assertNull(app.metadata.observe(original,Field.Lyrics).first())
        assertNull(app.metadata.observe(original,Field.Cover).first())
        assertTrue(app.cloud.fill(id).isEmpty())
        app.cloud.toggle(true)
        assertEquals(setOf(Field.Lyrics,Field.Cover),app.cloud.fill(id))
        assertTrue(app.cloud.fill(id).isEmpty())
        app.cloud.toggle(false)
        app.scanner.scan(ScanReason.Refresh).last()
        val file = db.metadata().file(id)!!
        val reader = MetadataRepository(app,db,AssetCache(app,db))
        for (field in listOf(Field.Cover, Field.Lyrics)) {
            assertEquals("网易云",file.source(field))
            val row = db.metadata().choices(id).single { it.field == field.key }
            assertEquals("65193",row.sourceRef)
            assertFalse(row.manual)
        }
        val text = reader.observe(file,Field.Lyrics).first()!!.decodeToString()
        val lyrics = LyricsParser.parse(text)
        assertTrue(lyrics.timed && lyrics.lines.size > 15)
        val bytes = reader.observe(file,Field.Cover).first()!!
        assertTrue(BitmapFactory.decodeByteArray(bytes,0,bytes.size).width > 100)
        app.assets.clear(CacheKind.Lyrics)
        assertNull(reader.observe(file,Field.Lyrics).first())
        assertNotNull(reader.observe(file,Field.Cover).first())
    }
}
