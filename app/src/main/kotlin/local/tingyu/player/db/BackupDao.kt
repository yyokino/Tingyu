package local.tingyu.player.db

import androidx.room.*

@Dao
interface BackupDao {
    @Query("SELECT * FROM track") suspend fun tracks(): List<TrackEntity>
    @Query("SELECT * FROM favorite") suspend fun favorites(): List<FavoriteEntity>
    @Query("SELECT * FROM playlist") suspend fun lists(): List<PlaylistEntity>
    @Query("SELECT * FROM playlist_item ORDER BY ordinal") suspend fun items(): List<PlaylistItemEntity>
    @Query("SELECT * FROM play_event") suspend fun events(): List<PlayEventEntity>
    @Query("SELECT * FROM setting WHERE name IN ('lyrics','audio','appearance')") suspend fun settings(): List<SettingEntity>
    @Query("SELECT * FROM restore_track") suspend fun mappings(): List<RestoreTrackEntity>
    @Query("SELECT * FROM playlist_import") suspend fun imports(): List<PlaylistImportEntity>
    @Upsert suspend fun put(row: RestoreTrackEntity)
    @Upsert suspend fun put(row: PlaylistImportEntity)
    @Query("UPDATE play_event SET track_id=:target WHERE track_id=:old") suspend fun moveHistory(old: String,target: String)
    @Query("UPDATE restore_track SET track_id=:target WHERE track_id=:old") suspend fun moveMapping(old: String,target: String)
    @Query("""DELETE FROM track WHERE state='unlinked' AND track_id=:id
        AND NOT EXISTS(SELECT 1 FROM queue_entry WHERE track_id=:id)
        AND NOT EXISTS(SELECT 1 FROM field_choice WHERE track_id=:id)
        AND NOT EXISTS(SELECT 1 FROM lyric_preference WHERE track_id=:id)""")
    suspend fun removePlaceholder(id: String)
}
