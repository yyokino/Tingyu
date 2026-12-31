package local.tingyu.player.backup

import local.tingyu.player.db.*
import local.tingyu.player.metadata.MAX_METADATA_CHARS

data class BackupTrack(val id: String,val title: String,val artist: String?,val album: String?,
                       val edition: String?,val duration: Long?,val digest: String?)
data class BackupList(val id: String,val name: String,val tracks: List<String>)

internal fun BackupList.conflictName(): String {
    val suffix = "（备份）"
    val prefix = name.take(MAX_METADATA_CHARS - suffix.length).dropLastWhile { it.isHighSurrogate() }
    return prefix + suffix
}

data class BackupV1(
    val sourceLibrary: String, val exportedAt: Long, val tracks: List<BackupTrack>,
    val favorites: List<FavoriteEntity>, val playlists: List<BackupList>,
    val events: List<PlayEventEntity>, val settings: Map<String,String>,
    val formatVersion: Int = 1,
)

fun TrackEntity.reference() = BackupTrack(trackId,title,artist,album,edition,durationMs,contentDigest)
