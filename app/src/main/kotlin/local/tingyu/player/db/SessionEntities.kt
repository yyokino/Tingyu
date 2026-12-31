package local.tingyu.player.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "queue_entry",
    primaryKeys = ["entry_id"],
    indices = [
        Index(value = ["track_id"], name = "queue_by_track"),
        Index(value = ["play_pos"], unique = true),
        Index(value = ["base_pos"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class QueueEntryEntity(
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "base_pos") val basePos: Long,
    @ColumnInfo(name = "play_pos") val playPos: Long,
)

@Entity(
    tableName = "session_snapshot",
    primaryKeys = ["singleton"],
    indices = [
        Index(value = ["current_event"]),
        Index(value = ["current_entry"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = PlayEventEntity::class, parentColumns = ["event_id"],
            childColumns = ["current_event"],
        ),
        ForeignKey(
            entity = QueueEntryEntity::class, parentColumns = ["entry_id"],
            childColumns = ["current_entry"],
        ),
    ],
)
data class SessionSnapshotEntity(
    @ColumnInfo(name = "singleton") val singleton: Long,
    @ColumnInfo(name = "seq") val seq: Long,
    @ColumnInfo(name = "queue_revision") val queueRevision: Long,
    @ColumnInfo(name = "current_entry") val currentEntry: String?,
    @ColumnInfo(name = "current_event") val currentEvent: String?,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "mode") val mode: String,
)
