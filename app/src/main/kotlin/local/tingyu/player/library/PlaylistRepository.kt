package local.tingyu.player.library

import androidx.room.withTransaction
import local.tingyu.player.db.*
import java.util.UUID

data class PlaylistDraft(
    val id: String = UUID.randomUUID().toString(), val name: String = "",
    val ids: List<String> = emptyList(), val revision: Long? = null,
)

sealed interface SaveResult {
    data class Saved(val list: PlaylistEntity) : SaveResult
    data object Conflict : SaveResult
}

class PlaylistRepository(private val db: TingyuDatabase) {
    private val dao = db.playlist()
    val favorites = dao.favorites()
    suspend fun setFavorite(trackId: String, enabled: Boolean) {
        if (enabled) dao.add(FavoriteEntity(trackId, System.currentTimeMillis())) else dao.remove(trackId)
    }

    suspend fun load(id: String) = db.withTransaction {
        dao.get(id)?.let { PlaylistDraft(id, it.name, dao.members(id), it.revision) }
    }

    suspend fun save(draft: PlaylistDraft, expectedRevision: Long?): SaveResult = db.withTransaction {
        require(draft.name.isNotBlank())
        val existing = dao.get(draft.id)
        if (existing?.revision != expectedRevision) return@withTransaction SaveResult.Conflict
        val row = PlaylistEntity(draft.id, draft.name.trim(), (expectedRevision ?: 0) + 1, System.currentTimeMillis())
        dao.put(row)
        dao.clear(draft.id)
        dao.insert(draft.ids.distinct().mapIndexed { i, id -> PlaylistItemEntity(draft.id, i.toLong(), id) })
        SaveResult.Saved(row)
    }
}
