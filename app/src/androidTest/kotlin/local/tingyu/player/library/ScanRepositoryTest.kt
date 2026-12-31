package local.tingyu.player.library

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import local.tingyu.player.db.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

fun memoryDb() = Room.inMemoryDatabaseBuilder(
    InstrumentationRegistry.getInstrumentation().targetContext, TingyuDatabase::class.java
).build()

class ScanRepositoryTest {
    private val db = memoryDb()
    private val dao = db.library()
    private var allowed = true
    private var version = "one"
    private var upper = 1L
    private var rows = listOf(MediaRow("external_primary", 1, "甲", "A.flac", 1000, null,
        generation = 1, fingerprint = "original"))
    private val source = object : ScanSource {
        override fun granted() = allowed
        override fun volumes() = setOf("external_primary")
        override fun version(volume: String) = version
        override fun generation(volume: String) = upper
        override fun batches(volume: String, after: Long?, through: Long) =
            rows.filter { it.generation in ((after ?: -1) + 1)..through }.chunked(32).asFlow()
    }
    private val repo = ScanRepository(db, source)
    private suspend fun scan(reason: ScanReason = ScanReason.Refresh) = repo.scan(reason).last()
    @After fun close() = db.close()

    @Test fun removalFollowsOriginalRecordingButNotReusedMediaId() = runBlocking {
        scan()
        val library = LibraryRepository(db)
        val track = dao.observeReady().first().single()
        val id = track.trackId
        db.playlist().add(FavoriteEntity(id, 100))
        db.history().put(PlayEventEntity("e", id, 100, null, 300, 1000, 200))
        library.remove(id)
        version = "rebuilt"
        rows = listOf(rows.single().copy(id = 8))
        assertEquals(ScanStatus.Empty, scan(ScanReason.Startup).status)
        assertEquals(id, library.removed.first().single().trackId)
        assertTrue(dao.playable().first().isEmpty())
        assertTrue(library.observe(Category.Recent, "").first().isEmpty())
        library.restore(id)
        assertEquals(track.firstAddedAt, dao.observeReady().first().single().firstAddedAt)
        assertEquals(id, db.playlist().favorites().first().single())
        assertEquals(id, library.observe(Category.Recent, "").first().single().id)
        library.remove(id)
        rows = listOf(rows.single().copy(fingerprint = "different", generation = 2))
        upper = 2
        scan()
        assertNotEquals(id, dao.observeReady().first().single().trackId)
        assertEquals(id, library.removed.first().single().trackId)
    }

    @Test fun cancelAndReplay() = runBlocking {
        scan()
        val old = dao.cursor("external_primary")
        val track = dao.observeReady().first().single()
        rows = listOf(rows.first().copy(title = "标签", generation = 2), rows.first().copy(id = 2, generation = 3))
        upper = 2
        repo.scan(ScanReason.Startup).collect { if (it.processed > 0) allowed = false }
        assertEquals(old, dao.cursor("external_primary"))
        allowed = true
        scan()
        val updated = dao.observeReady().first().single()
        assertEquals("标签", updated.title)
        assertEquals(track.firstAddedAt, updated.firstAddedAt)
        upper = 3
        scan(ScanReason.Startup)
        assertEquals(2, dao.observeReady().first().size)
    }

    @Test fun reusedMediaId() = runBlocking {
        scan()
        val old = dao.observeReady().first().single()
        db.openHelper.writableDatabase.execSQL("INSERT INTO favorite VALUES (?,1)", arrayOf(old.trackId))
        rows = listOf(rows.single().copy(fingerprint = "replacement", generation = 2))
        upper = 2
        scan()
        val new = dao.observeReady().first().single()
        assertNotEquals(old.trackId, new.trackId)
        assertEquals("missing", dao.track(old.trackId)?.state)
        db.openHelper.readableDatabase.query("SELECT track_id FROM favorite").use {
            assertTrue(it.moveToFirst())
            assertEquals(old.trackId, it.getString(0))
        }
        version = "two"
        rows = listOf(rows.single().copy(id = 8))
        scan(ScanReason.Startup)
        assertEquals(new.trackId, dao.observeReady().first().single().trackId)
    }

    @Test fun toggleFilter() = runBlocking {
        scan()
        val original = dao.observeReady().first()
        repo.setFilter(ScanFilter(excludedFormats = setOf("flac")))
        scan()
        assertTrue(dao.observeReady().first().isEmpty())
        repo.setFilter(ScanFilter())
        scan()
        assertEquals(original, dao.observeReady().first())
    }

    @Test fun firstBatchBeforeCompletion() = runBlocking {
        rows = (1L..300L).map { rows.first().copy(id = it) }
        repo.scan(ScanReason.First).collect {
            if (it.processed == 32) assertEquals(32, dao.observeReady().first().size)
        }
        scan(ScanReason.Startup)
        assertEquals(300, dao.observeReady().first().size)
    }

    @Test fun rebuildPreservesUnchangedBinding() = runBlocking {
        scan()
        val id = dao.playable().first().single().track.trackId
        version = "new"
        scan(ScanReason.Startup)
        assertEquals(listOf(id), dao.playable().first().map { it.track.trackId })
    }

    @Test fun interruptedFilterMustFinishOnStartup() = runBlocking {
        rows = (1L..64L).map { rows.first().copy(id = it) }
        scan()
        repo.setFilter(ScanFilter(excludedFormats = setOf("flac")))
        repo.scan(ScanReason.Refresh).first { it.processed == 32 }
        assertEquals(32, dao.countReady())
        scan(ScanReason.Startup)
        assertEquals(0, dao.countReady())
    }

    @Test fun sameTailDifferentAudio() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File.createTempFile("audio", ".wav", app.cacheDir)
        try {
            val bytes = ByteArray(64000)
            file.writeBytes(bytes)
            val uri = android.net.Uri.fromFile(file)
            val old = TrackIdentity.read(app, uri)
            bytes[22000] = 1
            file.writeBytes(bytes)
            assertNotNull(old)
            assertNotEquals(old, TrackIdentity.read(app, uri))
        } finally { file.delete() }
    }
}
