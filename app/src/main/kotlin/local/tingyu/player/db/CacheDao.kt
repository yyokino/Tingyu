package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CacheDao {
    @Query("SELECT COALESCE(SUM(bytes),0) FROM cache_entry WHERE kind=:kind") fun size(kind: String): Flow<Long>
    @Query("SELECT * FROM cache_entry WHERE kind=:kind AND cache_key=:key")
    suspend fun entry(kind: String, key: String): CacheEntryEntity?
    @Upsert suspend fun put(row: CacheEntryEntity)
    @Query("DELETE FROM cache_entry WHERE kind=:kind") suspend fun clear(kind: String)
    @Query("SELECT value_json FROM setting WHERE name=:name") suspend fun setting(name: String): String?
}
