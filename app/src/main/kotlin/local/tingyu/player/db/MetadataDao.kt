package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface MetadataDao {
    @Query("SELECT * FROM media_file WHERE track_id=:id") suspend fun file(id: String): MediaFileEntity?
    @Query("SELECT * FROM media_file WHERE track_id=:id") fun observeFile(id: String): Flow<MediaFileEntity?>
    @Query("SELECT * FROM field_choice WHERE track_id=:id") fun observe(id: String): Flow<List<FieldChoiceEntity>>
    @Query("SELECT * FROM field_choice WHERE track_id=:id") suspend fun choices(id: String): List<FieldChoiceEntity>
    @Upsert suspend fun put(row: FieldChoiceEntity)
    @Query("SELECT offset_ms FROM lyric_preference WHERE track_id=:id") fun offset(id: String): Flow<Long?>
    @Upsert suspend fun offset(row: LyricPreferenceEntity)
    @Query("""SELECT COUNT(*) FROM media_file m JOIN track t USING(track_id)
        WHERE volume=:volume AND relative_dir=:dir AND state='ready'
        AND (album IS NULL OR album!=:album OR COALESCE(album_artist,artist,'')!=:artist)""")
    suspend fun differentAlbums(volume: String, dir: String, album: String, artist: String): Int
}
