package local.tingyu.player.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "favorite",
    primaryKeys = ["track_id"],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class FavoriteEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(
    tableName = "playlist",
    primaryKeys = ["playlist_id"],
)
data class PlaylistEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "revision") val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "playlist_item",
    primaryKeys = ["playlist_id", "ordinal"],
    indices = [
        Index(value = ["track_id"], name = "playlist_by_track"),
        Index(value = ["playlist_id", "track_id"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class, parentColumns = ["playlist_id"],
            childColumns = ["playlist_id"], onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class PlaylistItemEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    @ColumnInfo(name = "ordinal") val ordinal: Long,
    @ColumnInfo(name = "track_id") val trackId: String,
)

@Entity(
    tableName = "setting",
    primaryKeys = ["name"],
)
data class SettingEntity(
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "value_json") val valueJson: String,
    @ColumnInfo(name = "customized") val customized: Boolean,
)

@Entity(
    tableName = "play_event",
    primaryKeys = ["event_id"],
    indices = [
        Index(value = ["qualified_at", "track_id"], name = "event_rank"),
        Index(value = ["track_id", "started_at"], name = "event_recent", orders = [Index.Order.ASC, Index.Order.DESC]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class PlayEventEntity(
    @ColumnInfo(name = "event_id") val eventId: String,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "qualified_at") val qualifiedAt: Long?,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "covered_ms", defaultValue = "0") val coveredMs: Long,
)

@Entity(
    tableName = "heard_range",
    primaryKeys = ["event_id", "start_ms"],
    foreignKeys = [
        ForeignKey(
            entity = PlayEventEntity::class, parentColumns = ["event_id"],
            childColumns = ["event_id"], onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class HeardRangeEntity(
    @ColumnInfo(name = "event_id") val eventId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
)
