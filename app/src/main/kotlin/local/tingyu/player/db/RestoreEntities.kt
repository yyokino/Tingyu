package local.tingyu.player.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "restore_track",
    primaryKeys = ["source_library", "source_track"],
    indices = [
        Index(value = ["track_id"], name = "restored_by_track"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["track_id"],
            childColumns = ["track_id"],
        ),
    ],
)
data class RestoreTrackEntity(
    @ColumnInfo(name = "source_library") val sourceLibrary: String,
    @ColumnInfo(name = "source_track") val sourceTrack: String,
    @ColumnInfo(name = "track_id") val trackId: String,
)

@Entity(
    tableName = "playlist_import",
    primaryKeys = ["source_library", "source_playlist", "content_version"],
    indices = [
        Index(value = ["local_playlist"], name = "import_by_playlist"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class, parentColumns = ["playlist_id"],
            childColumns = ["local_playlist"], onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistImportEntity(
    @ColumnInfo(name = "source_library") val sourceLibrary: String,
    @ColumnInfo(name = "source_playlist") val sourcePlaylist: String,
    @ColumnInfo(name = "content_version") val contentVersion: String,
    @ColumnInfo(name = "local_playlist") val localPlaylist: String,
)
