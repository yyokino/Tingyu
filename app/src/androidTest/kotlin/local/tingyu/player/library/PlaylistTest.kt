package local.tingyu.player.library

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import local.tingyu.player.history.track
import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    @Test fun cancelAndConflict() = runBlocking {
        val db = memoryDb()
        try {
            listOf("A","B").forEach { db.library().put(track(it)) }
            val repo = PlaylistRepository(db)
            val draft = PlaylistDraft(name = "通勤", ids = listOf("A","B","A"))
            val saved = (repo.save(draft, null) as SaveResult.Saved).list
            val edit = repo.load(saved.playlistId)!!
            assertEquals(listOf("A","B"), edit.ids)
            val cancelled = edit.copy(ids = listOf("B"))
            assertEquals(edit, PlaylistRepository(db).load(saved.playlistId))
            assertTrue(repo.save(edit.copy(ids = edit.ids.reversed()), saved.revision) is SaveResult.Saved)
            assertEquals(SaveResult.Conflict, repo.save(cancelled, saved.revision))
            assertEquals(listOf("B","A"), repo.load(saved.playlistId)!!.ids)
            repo.setFavorite("A", true)
            repo.setFavorite("A", true)
            assertEquals(listOf("A"), repo.favorites.first())
            repo.setFavorite("A", false)
            assertTrue(repo.favorites.first().isEmpty())
        } finally { db.close() }
    }
}
