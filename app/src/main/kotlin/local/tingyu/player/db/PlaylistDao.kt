package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT track_id FROM favorite ORDER BY added_at DESC, track_id")
    fun favorites(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(row: FavoriteEntity)
    @Query("DELETE FROM favorite WHERE track_id=:id") suspend fun remove(id: String)
    @Query("SELECT * FROM playlist ORDER BY updated_at DESC,playlist_id")
    fun playlists(): Flow<List<PlaylistEntity>>
    @Query("SELECT * FROM playlist_item ORDER BY ordinal")
    fun items(): Flow<List<PlaylistItemEntity>>
    @Query("SELECT * FROM playlist WHERE playlist_id=:id") suspend fun get(id: String): PlaylistEntity?
    @Query("SELECT track_id FROM playlist_item WHERE playlist_id=:id ORDER BY ordinal")
    suspend fun members(id: String): List<String>
    @Upsert suspend fun put(row: PlaylistEntity)
    @Query("DELETE FROM playlist_item WHERE playlist_id=:id") suspend fun clear(id: String)
    @Insert suspend fun insert(rows: List<PlaylistItemEntity>)
}
