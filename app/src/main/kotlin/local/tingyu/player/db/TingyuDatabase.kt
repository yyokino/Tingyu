package local.tingyu.player.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        MediaFileEntity::class,
        ScanCursorEntity::class,
        FieldChoiceEntity::class,
        LyricPreferenceEntity::class,
        CacheEntryEntity::class,
        FavoriteEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        SettingEntity::class,
        PlayEventEntity::class,
        HeardRangeEntity::class,
        QueueEntryEntity::class,
        SessionSnapshotEntity::class,
        RestoreTrackEntity::class,
        PlaylistImportEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class TingyuDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun settings(): SettingsDao
    abstract fun history(): HistoryDao
    abstract fun session(): SessionDao
    abstract fun playlist(): PlaylistDao
    abstract fun metadata(): MetadataDao
    abstract fun cache(): CacheDao
    abstract fun backup(): BackupDao
}
