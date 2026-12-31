package local.tingyu.player.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "track",
    primaryKeys = ["track_id"],
    indices = [
        Index(value = ["content_digest"], name = "track_by_digest"),
        Index(value = ["state", "first_added_at", "track_id"], name = "track_by_added"),
        Index(value = ["state", "sort_key", "track_id"], name = "track_by_name"),
    ],
)
data class TrackEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "first_added_at") val firstAddedAt: Long?,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "artist") val artist: String?,
    @ColumnInfo(name = "album") val album: String?,
    @ColumnInfo(name = "album_artist") val albumArtist: String?,
    @ColumnInfo(name = "edition") val edition: String?,
    @ColumnInfo(name = "sort_key") val sortKey: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "content_digest") val contentDigest: String?,
    @ColumnInfo(name = "state") val state: String,
)

@Entity(
    tableName = "media_file",
    primaryKeys = ["track_id"],
    indices = [
        Index(value = ["volume", "media_id"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class MediaFileEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "volume") val volume: String,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "uri") val uri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "relative_dir") val relativeDir: String?,
    @ColumnInfo(name = "bytes") val bytes: Long,
    @ColumnInfo(name = "generation") val generation: Long,
    @ColumnInfo(name = "file_revision") val fileRevision: Long,
    @ColumnInfo(name = "format") val format: String?,
    @ColumnInfo(name = "sample_rate") val sampleRate: Long?,
    @ColumnInfo(name = "bit_depth") val bitDepth: Long?,
    @ColumnInfo(name = "bitrate") val bitrate: Long?,
    @ColumnInfo(name = "raw_tags") val rawTags: String?,
)

@Entity(
    tableName = "scan_cursor",
    primaryKeys = ["volume"],
)
data class ScanCursorEntity(
    @ColumnInfo(name = "volume") val volume: String,
    @ColumnInfo(name = "store_version") val storeVersion: String,
    @ColumnInfo(name = "generation") val generation: Long,
    @ColumnInfo(name = "last_complete_at") val lastCompleteAt: Long,
)

@Entity(
    tableName = "field_choice",
    primaryKeys = ["track_id", "field"],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class FieldChoiceEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "field") val field: String,
    @ColumnInfo(name = "source") val source: String,
    @ColumnInfo(name = "source_ref") val sourceRef: String?,
    @ColumnInfo(name = "manual") val manual: Boolean,
    @ColumnInfo(name = "revision") val revision: Long,
)

@Entity(
    tableName = "lyric_preference",
    primaryKeys = ["track_id"],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class LyricPreferenceEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "offset_ms") val offsetMs: Long,
)

@Entity(
    tableName = "cache_entry",
    primaryKeys = ["kind", "cache_key"],
    indices = [
        Index(value = ["relative_file"], unique = true),
    ],
)
data class CacheEntryEntity(
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "cache_key") val cacheKey: String,
    @ColumnInfo(name = "relative_file") val relativeFile: String,
    @ColumnInfo(name = "bytes") val bytes: Long,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Long,
)
