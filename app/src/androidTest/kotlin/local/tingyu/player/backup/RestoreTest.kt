package local.tingyu.player.backup

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import local.tingyu.player.library.memoryDb
import local.tingyu.player.db.*
import local.tingyu.player.history.track
import local.tingyu.player.metadata.grantedApp
import org.junit.*
import org.junit.Assert.*

class RestoreTest {
    private val db = memoryDb()
    private val repo = BackupRepository(grantedApp(),db)
    private val merger = RestoreMerger(db)
    private val data = fixture()
    @After fun close() = db.close()

    @Test fun portableSettingsKeepLocalEqualizer() = runBlocking {
        val target = local.tingyu.player.playback.AudioSettings(eq = true, custom = true, bands = listOf(4))
        val portable = local.tingyu.player.playback.AudioSettings(seconds = 6)
        val theme = local.tingyu.player.ui.theme.Appearance(mode = 1)
        val backup = data.copy(settings = mapOf("audio" to portable.encode(),"appearance" to theme.encode()))
        db.settings().put(SettingEntity("audio",target.encode(),true))
        db.settings().put(SettingEntity("appearance",local.tingyu.player.ui.theme.Appearance().encode(),true))
        assertEquals(setOf("audio","appearance"),repo.preview(backup).differences)
        merger.apply(repo.preview(backup),false)
        assertEquals(target.encode(),db.cache().setting("audio"))
        assertEquals(local.tingyu.player.ui.theme.Appearance().encode(),db.cache().setting("appearance"))
        merger.apply(repo.preview(backup),true)
        assertEquals(target.copy(seconds = 6).encode(),db.cache().setting("audio"))
        assertEquals(theme.encode(),db.cache().setting("appearance"))
        assertTrue(repo.preview(backup).differences.isEmpty())
    }

    @Test fun importTwice() = runBlocking {
        val list = data.playlists.single()
        db.playlist().put(PlaylistEntity(list.id,"旅途",1,1))
        db.settings().put(SettingEntity("lyrics","[20,10,true,true]",true))
        repeat(2) {
            assertEquals(RestoreResult.Done,merger.apply(repo.preview(data),false))
        }
        assertEquals(2,db.playlist().playlists().first().size)
        assertEquals(1L,db.history().ranking(0,1000).first().single().plays)
        assertEquals("[20,10,true,true]",db.cache().setting("lyrics"))
        val placeholder = db.library().observeAll().first().single()
        assertEquals("unlinked",placeholder.state)
        val key = id()
        val twin = id()
        for (k in listOf(key,twin)) db.library().put(track(k).copy(contentDigest = "1".repeat(64)))
        assertEquals(0,Relinker(db).reconcile())
        db.library().state(twin,"missing")
        assertEquals(1,Relinker(db).reconcile())
        assertNull(db.library().track(placeholder.trackId))
        assertEquals(listOf(key),db.playlist().favorites().first())
        assertEquals(key,db.playlist().items().first().single().trackId)
        val event = data.events.single()
        merger.apply(repo.preview(data.copy(events = listOf(event.copy(qualifiedAt = null,coveredMs = 1)))),true)
        assertEquals(510L,db.history().event(event.eventId)?.qualifiedAt)
        assertEquals(1L,db.history().ranking(0,1000).first().single().plays)
        assertEquals(data.settings["lyrics"],db.cache().setting("lyrics"))
        assertEquals(2,db.playlist().playlists().first().size)
    }
    @Test fun stalePreview() = runBlocking {
        val p = repo.preview(data)
        db.playlist().put(PlaylistEntity(data.playlists.first().id,"新名",1,10))
        assertEquals(RestoreResult.Stale,merger.apply(p,false))
        assertTrue(db.backup().mappings().isEmpty())
    }
    @Test fun sameNameInOneFileAndIncompatibleDurations() = runBlocking {
        val list = data.playlists.single()
        val p = repo.preview(data.copy(playlists = listOf(list,list.copy(id = id()))))
        assertEquals(1,p.conflicts)
        merger.apply(p,false)
        assertEquals(setOf("旅途","旅途（备份）"),db.backup().lists().map { it.name }.toSet())
    }
    @Test fun rejectInvalidEventMerge() = runBlocking {
        merger.apply(repo.preview(data),false)
        val e = data.events.single()
        val changed = data.copy(events = listOf(e.copy(durationMs = 2000,coveredMs = 1500)))
        assertTrue(runCatching { repo.preview(changed) }.isFailure)
    }
    @Test fun twoLibrariesSameListAndFaultRollback() = runBlocking {
        val key = id()
        db.library().put(track(key).copy(contentDigest = "1".repeat(64)))
        merger.apply(repo.preview(data),false)
        val foreign = data.copy(sourceLibrary = id(), events = emptyList())
        assertEquals(1,repo.preview(foreign).conflicts)
        val old = db.backup().mappings()
        val preview = repo.preview(foreign)
        assertTrue(runCatching { merger.apply(preview,false) { if (it == 95) error("故障") } }.isFailure)
        assertEquals(old,db.backup().mappings())
        assertEquals(1,db.backup().lists().size)
        merger.apply(repo.preview(foreign),false)
        assertEquals(2,db.backup().lists().size)
        assertEquals(1,db.backup().favorites().size)
    }

    @Test fun laterDigestCanLinkPreviousBackup() = runBlocking {
        val key = id()
        db.library().put(track(key).copy(contentDigest = "1".repeat(64)))
        val partial = data.copy(tracks = data.tracks.map { it.copy(digest = null) })
        merger.apply(repo.preview(partial),false)
        assertEquals(0,Relinker(db).reconcile())
        merger.apply(repo.preview(data),false)
        Relinker(db).reconcile()
        assertEquals(listOf(key),db.playlist().favorites().first())
        assertEquals(key,db.history().event(data.events.single().eventId)?.trackId)
    }
    @Test fun cancelDuringWrite() = runBlocking {
        val p = repo.preview(data)
        val job = launch { merger.apply(p,true) { if (it == 95) { cancel(); ensureActive() } } }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(db.library().observeAll().first().isEmpty())
        assertTrue(db.history().recent().first().isEmpty())
        assertTrue(db.playlist().favorites().first().isEmpty())
        assertTrue(db.backup().settings().isEmpty())
        assertTrue(db.backup().lists().isEmpty())
        assertTrue(db.backup().mappings().isEmpty())
    }
}
