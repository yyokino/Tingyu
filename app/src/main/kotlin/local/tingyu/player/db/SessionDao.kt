package local.tingyu.player.db

import androidx.room.*
import local.tingyu.player.history.*
import local.tingyu.player.playback.*

@Dao
interface SessionDao {
    @Query("SELECT * FROM session_snapshot WHERE singleton=1")
    suspend fun snapshot(): SessionSnapshotEntity?
    @Query("SELECT * FROM queue_entry ORDER BY play_pos")
    suspend fun entries(): List<QueueEntryEntity>
    @Query("SELECT EXISTS(SELECT 1 FROM setting WHERE name='searchWrap' AND value_json='true')")
    suspend fun searchWrap(): Boolean
    @Query("DELETE FROM session_snapshot") suspend fun unlink()
    @Query("DELETE FROM queue_entry") suspend fun clear()
    @Insert suspend fun insert(entries: List<QueueEntryEntity>)
    @Upsert suspend fun put(snapshot: SessionSnapshotEntity)

    @Query("""SELECT track.* FROM track JOIN queue_entry USING(track_id)""")
    suspend fun tracks(): List<TrackEntity>

    @Transaction
    suspend fun restore(): SessionSnapshot? {
        val row = snapshot() ?: return null
        val tracks = tracks().associateBy { it.trackId }
        val rows = entries()
        val order = rows.map {
            val track = tracks.getValue(it.trackId)
            Entry(it.entryId, track.trackId, track.title, track.durationMs, track.artist)
        }
        val base = rows.sortedBy { it.basePos }.map { order[it.playPos.toInt()] }
        val mode = PlayMode.entries.first { it.name.lowercase() == row.mode }
        val queue = QueueState(base, order, row.currentEntry, mode, row.queueRevision, searchWrap = searchWrap())
        val change = row.currentEvent?.let { id ->
            HistoryChange(event(id), intervals(id).map { HeardRange(it.startMs, it.endMs) })
        }
        return SessionSnapshot(row.seq, queue, row.positionMs, change)
    }

    @Query("SELECT * FROM play_event WHERE event_id=:id") suspend fun event(id: String): PlayEventEntity
    @Query("SELECT * FROM heard_range WHERE event_id=:id ORDER BY start_ms")
    suspend fun intervals(id: String): List<HeardRangeEntity>
}
