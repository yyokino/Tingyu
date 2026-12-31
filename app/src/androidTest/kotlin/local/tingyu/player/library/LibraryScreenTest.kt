package local.tingyu.player.library

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import local.tingyu.player.history.track
import org.junit.Assert.*
import org.junit.Test

class LibraryScreenTest {
    @Test fun sameAlbumName() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.library()
            dao.put(track("A", "船子").copy(artist = "甲", album = "海"))
            dao.put(track("B", "Live").copy(artist = "乙", album = "海"))
            dao.put(track("C", "龘♪"))
            val repo = LibraryRepository(db)
            assertEquals(2, repo.observe(Category.Albums, "海").first().size)
            assertEquals(1, repo.observe(Category.Songs, "甲").first().size)
            assertEquals("龘♪", repo.observe(Category.Songs, "♪").first().single().title)
            assertTrue(repo.observe(Category.Artists, "").first().any { it.title == "未知歌手" })
            assertTrue(repo.observe(Category.Songs, "不存在").first().isEmpty())
        } finally { db.close() }
    }
}
