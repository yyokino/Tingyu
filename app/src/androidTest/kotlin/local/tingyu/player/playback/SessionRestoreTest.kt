package local.tingyu.player.playback

import kotlinx.coroutines.runBlocking
import local.tingyu.player.db.*
import local.tingyu.player.history.*
import local.tingyu.player.library.memoryDb
import org.junit.*
import org.junit.Assert.*

class SessionRestoreTest {
    private val db = memoryDb()
    private val writer = SnapshotWriter(db)
    private val items = listOf("A","B").map { Entry("e$it", it, it, 200000) }
    private val queue = QueueState(items, items.reversed(), "eA", PlayMode.Shuffle, 4)
    @Before fun seed() = runBlocking { items.forEach { db.library().put(track(it.key)) } }
    @After fun close() { writer.close(); db.close() }

    @Test fun searchBoundaryRestoresWithSnapshotAndEndsWithNewQueue() = runBlocking {
        val hit = QueuePolicy.search(queue.copy(mode = PlayMode.Ordered), items.first(), setOf("A","B")) { items }
        writer.enqueue(Checkpoint(1, hit, 1800, null, emptyList()))
        val restored = writer.restore()!!
        assertEquals("eB", QueuePolicy.reduce(restored.queue, QueueAction.Next(false)).currentId)
        assertTrue(QueuePolicy.reduce(restored.queue, QueueAction.Next(true)).ended)
        assertFalse(restored.wantsPlay)
        writer.enqueue(Checkpoint(2, queue.copy(revision = hit.revision + 1), 0, null, emptyList()))
        val ordinary = writer.restore()!!
        assertFalse(ordinary.queue.searchWrap)
        assertEquals(PlayMode.Shuffle, ordinary.queue.mode)
    }

    @Test fun staleSeq() = runBlocking {
        writer.enqueue(Checkpoint(12, queue, 4567, null, emptyList()))
        writer.enqueue(Checkpoint(11, queue.copy(currentId = "eB"), 11, null, emptyList()))
        val result = writer.restore()!!
        assertEquals(12L, result.seq)
        assertEquals(queue, result.queue)
        assertEquals(4567L, result.positionMs)
        assertFalse(result.wantsPlay)
        writer.enqueue(Checkpoint(13, QueuePolicy.reduce(queue, QueueAction.Clear), 0, null, emptyList()))
        assertNull(writer.restore()!!.queue.currentId)
        assertEquals(0L, writer.restore()!!.positionMs)
    }

    @Test fun restartEitherSide() = runBlocking {
        for ((i, item) in items.withIndex()) {
            val changes = items.map {
                HistoryChange(PlayEventEntity("p${it.key}$i", it.key, 1, null, null, 200000, 3000),
                    listOf(HeardRange(0,3000)))
            }
            writer.enqueue(Checkpoint(i + 1L, queue.copy(currentId = item.id), 3000,
                changes[i].event.eventId, changes))
            val result = writer.restore()!!
            assertEquals(item.id, result.queue.currentId)
            assertEquals(changes[i], result.event)
            assertEquals(listOf(changes[i].event), db.history().unfinished())
            assertFalse(result.wantsPlay)
        }
    }
}
