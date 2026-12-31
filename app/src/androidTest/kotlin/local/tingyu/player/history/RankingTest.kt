package local.tingyu.player.history

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import local.tingyu.player.db.*
import local.tingyu.player.library.Category
import local.tingyu.player.library.LibraryRepository
import local.tingyu.player.library.memoryDb
import org.junit.Assert.*
import org.junit.Test

fun track(id: String, name: String = id) = TrackEntity(id, 1, name, null, null, null, null, name, 200000, null, "ready")

class RankingTest {
    @Test fun progressOnlyDoesNotRepublishHistory() {
        // 等两个查询协程都退出后再关闭内存数据库，避免最后一次失效通知仍在执行。
        val db = memoryDb()
        try { verifyHistoryUpdates(db) } finally { db.close() }
    }

    private fun verifyHistoryUpdates(db: TingyuDatabase) = runBlocking {
        val library = LibraryRepository(db)
        val dao = db.history()
        db.library().put(track("A"))
        db.library().put(track("B"))
        val event = PlayEventEntity("a", "A", 1, null, null, 200000, 100)
        dao.put(event)
        val recent = library.observe(Category.Recent, "").produceIn(this)
        val ranking = library.observe(Category.Ranking, "", RankingPeriod.Total).produceIn(this)
        try {
            withTimeout(5000) {
                assertEquals("A", recent.receive().single().id)
                assertTrue(ranking.receive().isEmpty())
            }
            dao.put(event.copy(coveredMs = 5100))
            assertNull(withTimeoutOrNull(750) { recent.receive() })
            assertTrue(ranking.tryReceive().isFailure)
            dao.put(event.copy(qualifiedAt = 100001, coveredMs = 100000))
            dao.put(PlayEventEntity("b", "B", 100002, null, null, 200000, 100))
            withTimeout(5000) {
                assertEquals(listOf("B", "A"), recent.receive().map { it.id })
                assertEquals("A", ranking.receive().single().id)
            }
        } finally {
            recent.cancel()
            ranking.cancel()
        }
    }

    @Test fun periodAndRecent() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.history()
            "ABCD".forEach { db.library().put(track(it.toString())) }
            listOf("A","B","C","D","B").forEachIndexed { index, id ->
                dao.put(PlayEventEntity("$index", id, index.toLong(), if (index == 4) null else index + 10L,
                    null, 200000, if (index == 4) 100 else 100000))
            }
            assertEquals(listOf("B","D","C"), dao.recent().first().take(3))
            assertEquals(listOf("B","C"), dao.ranking(11,13).first().map { it.trackId })
        } finally { db.close() }
    }
}
