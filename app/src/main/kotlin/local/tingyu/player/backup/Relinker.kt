package local.tingyu.player.backup

import androidx.room.withTransaction
import local.tingyu.player.db.*

class Relinker(private val db: TingyuDatabase) {
    suspend fun reconcile(): Int = db.withTransaction {
        val dao = db.backup()
        val maps = dao.mappings()
        if (maps.isEmpty()) return@withTransaction 0
        val tracks = dao.tracks().associateBy { it.trackId }
        val targets = tracks.values.filter { it.state == "ready" }.groupBy { it.contentDigest }
        val counts = maps.groupingBy { it.sourceLibrary to tracks[it.trackId]?.contentDigest }.eachCount()
        val moves = mutableMapOf<String,String>()
        for ((id,rows) in maps.groupBy { it.trackId }) {
            val old = tracks[id]?.takeIf { it.state == "unlinked" } ?: continue
            val digest = old.contentDigest ?: continue
            if (rows.any { counts[it.sourceLibrary to digest] != 1 }) continue
            val target = targets[digest]?.singleOrNull() ?: continue
            moves[id] = target.trackId
        }
        if (moves.isEmpty()) return@withTransaction 0
        for (f in dao.favorites()) {
            val id = moves[f.trackId] ?: continue
            db.playlist().add(f.copy(trackId = id))
            db.playlist().remove(f.trackId)
        }
        for ((id,rows) in dao.items().groupBy { it.playlistId }) {
            if (rows.none { it.trackId in moves }) continue
            val list = db.playlist().get(id) ?: continue
            val keys = rows.map { moves[it.trackId] ?: it.trackId }.distinct()
            db.playlist().clear(id)
            db.playlist().insert(keys.mapIndexed { i,key -> PlaylistItemEntity(id,i.toLong(),key) })
            db.playlist().put(list.copy(revision = list.revision+1,updatedAt = System.currentTimeMillis()))
        }
        for ((old,target) in moves) {
            dao.moveHistory(old,target)
            dao.moveMapping(old,target)
            dao.removePlaceholder(old)
        }
        moves.size
    }
}
