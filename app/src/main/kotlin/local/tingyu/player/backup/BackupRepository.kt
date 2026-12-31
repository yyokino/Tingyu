package local.tingyu.player.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.*
import local.tingyu.player.db.*
import java.util.UUID

data class ExportResult(val tracks: Int,val events: Int,val noDigest: Int)
class RestorePreview internal constructor(
    internal val data: BackupV1,
    internal val local: LocalState,
    internal val matches: Map<String,String?>,
    val linked: Int, val duplicates: Int, internal val copies: Set<String>, val differences: Set<String>,
) {
    val conflicts get() = copies.size
    val unlinked get() = data.tracks.size-linked
}

internal data class LocalState(
    val library: String?,
    val tracks: Map<String,TrackEntity>, val favorites: Map<String,FavoriteEntity>,
    val lists: Map<String,PlaylistEntity>, val items: Map<String,List<String>>,
    val events: Map<String,PlayEventEntity>, val settings: Map<String,SettingEntity>,
    val mappings: Map<String,String>, val imports: Map<String,List<PlaylistImportEntity>>, val foreignLists: Set<String>,
)

internal suspend fun TingyuDatabase.localState(b: BackupV1): LocalState {
    val dao = backup()
    val eventIds = b.events.mapTo(hashSetOf()) { it.eventId }
    val imports = dao.imports()
    return LocalState(cache().setting("sourceLibrary"),dao.tracks().associateBy { it.trackId },
        dao.favorites().associateBy { it.trackId },dao.lists().associateBy { it.playlistId },
        dao.items().groupBy({ it.playlistId },{ it.trackId }),
        dao.events().filter { it.eventId in eventIds }.associateBy { it.eventId },
        dao.settings().associateBy { it.name },
        dao.mappings().filter { it.sourceLibrary == b.sourceLibrary }.associate { it.sourceTrack to it.trackId },
        imports.filter { it.sourceLibrary == b.sourceLibrary }.groupBy { it.sourcePlaylist },
        imports.filter { it.sourceLibrary != b.sourceLibrary }.mapTo(hashSetOf()) { it.localPlaylist })
}

private fun SettingEntity.portableJson(): String = if (name == "audio")
    local.tingyu.player.playback.AudioSettings.decode(valueJson).portable().encode() else valueJson

class BackupRepository(context: Context,private val db: TingyuDatabase) {
    private val resolver = context.contentResolver
    suspend fun export(target: Uri): ExportResult = withContext(Dispatchers.IO) {
        val data = db.withTransaction {
            val dao = db.backup()
            val library = db.cache().setting("sourceLibrary") ?: UUID.randomUUID().toString().also {
                db.settings().put(SettingEntity("sourceLibrary",it,false))
            }
            val favorites = dao.favorites()
            val events = dao.events()
            val items = dao.items().groupBy({ it.playlistId },{ it.trackId })
            val ids = favorites.mapTo(hashSetOf()) { it.trackId }
            events.forEach { ids.add(it.trackId) }
            items.values.forEach { ids.addAll(it) }
            BackupV1(library,System.currentTimeMillis(),dao.tracks().filter { it.trackId in ids }.map { it.reference() },
                favorites,dao.lists().map { BackupList(it.playlistId,it.name,items[it.playlistId].orEmpty()) },
                events,dao.settings().filter { it.customized }.associate { it.name to it.portableJson() })
        }
        val json = BackupCodec.encode(data)
        require(BackupCodec.decode(json) == data)
        ensureActive()
        requireNotNull(resolver.openOutputStream(target,"wt")).use { it.write(json.toByteArray()) }
        ExportResult(data.tracks.size,data.events.size,data.tracks.count { it.digest == null })
    }

    suspend fun preview(source: Uri): RestorePreview = withContext(Dispatchers.IO) {
        val data = requireNotNull(resolver.openInputStream(source)).use { input ->
            BackupCodec.decode(input) { ensureActive() }
        }
        preview(data)
    }

    suspend fun preview(b: BackupV1): RestorePreview = withContext(Dispatchers.Default) {
        BackupCodec.validate(b)
        val s = db.withTransaction { db.localState(b) }
        val sources = b.tracks.groupBy { it.digest }
        val targets = s.tracks.values.filter { it.state == "ready" && it.contentDigest != null }
            .map { it.reference() }.groupBy { it.digest }
        val matches = b.tracks.associate { t ->
            val known = s.mappings[t.id] ?: t.id.takeIf { s.library == b.sourceLibrary && it in s.tracks }
            t.id to (known ?: TrackMatcher.unique(t,sources.getValue(t.digest),targets[t.digest].orEmpty()))
        }
        for (e in b.events) {
            val old = s.events[e.eventId] ?: continue
            require(old.trackId == matches[e.trackId] && old.startedAt == e.startedAt) { "历史事件 ID 冲突" }
            val duration = old.durationMs ?: e.durationMs
            require(duration == null || maxOf(old.coveredMs,e.coveredMs) <= duration) { "历史事件 ID 冲突" }
        }
        val names = s.lists.values.mapTo(hashSetOf()) { it.name }
        val conflicts = mutableSetOf<String>()
        for (list in b.playlists) {
            if (s.imported(list) || s.identical(list,matches)) continue
            val copy = list.id in s.lists || list.name in names || list.id in s.imports
            if (copy) conflicts.add(list.id)
            names.add(if (copy) list.conflictName() else list.name)
        }
        val linked = matches.values.count { it != null && s.tracks[it]?.state != "unlinked" }
        RestorePreview(b,s,matches,linked,s.events.size,conflicts,
            b.settings.filter { (k,v) -> s.settings[k]?.portableJson() != v }.keys)
    }
}
