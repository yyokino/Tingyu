package local.tingyu.player.metadata

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import local.tingyu.player.library.*
import local.tingyu.player.db.*
import local.tingyu.player.history.track
import org.junit.Assert.*
import org.junit.Test

class AssetCacheTest {
    @Test fun failedClearRemainsRetryable() = runBlocking {
        val app = grantedApp()
        val key = AssetKey(CacheKind.Lyrics,"a",1,"local")
        val cache = app.assets
        val epoch = cache.epoch(key.kind)
        assertTrue(cache.putIfCurrent(key,epoch,byteArrayOf(1)))
        val dir = java.io.File(app.filesDir,"assets/Lyrics")
        assertTrue(dir.setWritable(false,false))
        try {
            assertTrue(runCatching { cache.clear(key.kind) }.isFailure)
            assertEquals(1L,cache.size(key.kind).first())
            assertFalse(cache.putIfCurrent(key,epoch,byteArrayOf(2)))
        } finally { dir.setWritable(true,true) }
        cache.clear(key.kind)
        assertEquals(0L,cache.size(key.kind).first())
    }
    @Test fun lateWriteAfterClear() = runBlocking {
        val app = grantedApp()
        val db = app.database
        val c = app.assets
        val l = AssetKey(CacheKind.Lyrics,"a",1,"tag")
        val p = l.copy(kind = CacheKind.Cover)
        db.library().put(track("a"))
        db.metadata().offset(LyricPreferenceEntity("a",500))
        db.metadata().put(FieldChoiceEntity("a","lyrics","manual","text",true,1))
        db.playlist().add(FavoriteEntity("a",1))
        db.history().put(PlayEventEntity("e","a",1,null,5,10,4))
        PlaylistRepository(db).save(PlaylistDraft("p","清晨",listOf("a")),null)
        val e = c.epoch(l.kind)
        assertTrue(c.putIfCurrent(l,e,byteArrayOf(1)))
        assertTrue(c.putIfCurrent(p,c.epoch(p.kind),byteArrayOf(2)))
        c.clear(l.kind)
        assertFalse(c.putIfCurrent(l,e,byteArrayOf(3)))
        assertNull(c.get(l))
        assertNull(c.get(p.copy(revision = 2)))
        assertArrayEquals(byteArrayOf(2),AssetCache(app,db).get(p))
        assertEquals(500L,db.metadata().offset("a").first())
        assertEquals(listOf("lyrics"),db.library().locked("a"))
        assertEquals(listOf("a"),db.playlist().members("p"))
        assertEquals(listOf("a"),db.playlist().favorites().first())
        assertEquals(4L,db.history().event("e")!!.coveredMs)
    }
    @Test fun realWaveform() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val file = app.database.library().observeFiles().first().first { it.bytes == 5731193L }
        val wave = app.waveforms.observe(file.trackId,file.fileRevision).first()
        assertTrue(wave.peaks.distinct().size > 5)
        assertTrue(app.waveforms.observe(file.trackId,file.fileRevision+1).first().peaks.isEmpty())
    }
}
