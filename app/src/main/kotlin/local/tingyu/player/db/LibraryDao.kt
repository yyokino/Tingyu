package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// 移除是本机的列表偏好，独立于扫描维护的文件状态。
private const val VISIBLE_TRACK = "NOT EXISTS (SELECT 1 FROM setting WHERE name='removed.' || track.track_id)"

data class IndexedTrack(
    @Embedded val track: TrackEntity,
    val volume: String, @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "display_name") val filename: String, val generation: Long,
)

@Dao
interface LibraryDao {
    @Query("""SELECT track.*,volume,media_id,display_name,generation
        FROM track JOIN media_file USING(track_id) WHERE state='ready' AND $VISIBLE_TRACK""")
    fun playable(): Flow<List<IndexedTrack>>
    @Query("SELECT * FROM track WHERE state='ready' AND $VISIBLE_TRACK ORDER BY sort_key,track_id")
    fun observeReady(): Flow<List<TrackEntity>>
    @Query("SELECT * FROM track WHERE $VISIBLE_TRACK ORDER BY sort_key,track_id")
    fun observeAll(): Flow<List<TrackEntity>>
    @Query("SELECT * FROM track WHERE NOT ($VISIBLE_TRACK) ORDER BY sort_key,track_id")
    fun removed(): Flow<List<TrackEntity>>
    @Query("DELETE FROM setting WHERE name='removed.' || :id")
    suspend fun restoreTrack(id: String)
    @Query("SELECT * FROM media_file") fun observeFiles(): Flow<List<MediaFileEntity>>
    @Query("SELECT * FROM track WHERE track_id=:id") suspend fun track(id: String): TrackEntity?
    @Query("SELECT * FROM media_file WHERE volume=:volume") suspend fun files(volume: String): List<MediaFileEntity>
    @Query("""SELECT EXISTS(SELECT 1 FROM media_file JOIN track USING(track_id)
        WHERE volume=:volume AND state='offline')""")
    suspend fun hasOffline(volume: String): Boolean
    @Query("SELECT DISTINCT volume FROM media_file") suspend fun knownVolumes(): List<String>
    @Query("SELECT * FROM scan_cursor WHERE volume=:volume") suspend fun cursor(volume: String): ScanCursorEntity?
    @Query("SELECT field FROM field_choice WHERE track_id=:id AND manual=1")
    suspend fun locked(id: String): List<String>
    @Upsert suspend fun put(track: TrackEntity)
    @Upsert suspend fun put(file: MediaFileEntity)
    @Upsert suspend fun put(cursor: ScanCursorEntity)
    @Query("DELETE FROM media_file WHERE track_id=:id") suspend fun detach(id: String)
    @Query("UPDATE track SET state=:state WHERE track_id=:id") suspend fun state(id: String, state: String)
    @Query("SELECT COUNT(*) FROM track WHERE state='ready' AND $VISIBLE_TRACK") suspend fun countReady(): Int
}
