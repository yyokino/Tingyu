package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

data class RankRow(@ColumnInfo(name = "track_id") val trackId: String, val plays: Long)

@Dao
interface HistoryDao {
    @Query("SELECT track_id FROM play_event GROUP BY track_id ORDER BY MAX(started_at) DESC, track_id")
    fun recent(): Flow<List<String>>

    @Query("""SELECT track_id, COUNT(*) AS plays FROM play_event
        WHERE qualified_at >= :fromMs AND qualified_at < :untilMs
        GROUP BY track_id ORDER BY plays DESC, track_id""")
    fun ranking(fromMs: Long, untilMs: Long): Flow<List<RankRow>>

    @Upsert suspend fun put(row: PlayEventEntity)
    @Insert suspend fun insertRanges(rows: List<HeardRangeEntity>)
    @Query("DELETE FROM heard_range WHERE event_id=:id") suspend fun clearRanges(id: String)
    @Query("SELECT * FROM play_event WHERE event_id=:id") suspend fun event(id: String): PlayEventEntity?
    @Query("SELECT * FROM heard_range WHERE event_id=:id ORDER BY start_ms")
    suspend fun ranges(id: String): List<HeardRangeEntity>
    @Query("SELECT * FROM play_event WHERE ended_at IS NULL") suspend fun unfinished(): List<PlayEventEntity>
}
