package local.tingyu.player.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM setting WHERE name=:name")
    fun observe(name: String): Flow<SettingEntity?>
    @Query("DELETE FROM setting WHERE name='scanPending'") suspend fun finishFilter()
    @Upsert suspend fun put(setting: SettingEntity)
}
