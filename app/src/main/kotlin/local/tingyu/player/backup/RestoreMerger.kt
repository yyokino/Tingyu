package local.tingyu.player.backup

import androidx.room.withTransaction
import kotlinx.coroutines.*
import local.tingyu.player.db.*
import java.util.UUID
import java.security.MessageDigest

enum class RestoreResult { Done, Stale }

private fun BackupList.version() = MessageDigest.getInstance("SHA-256")
    .digest(tracks.joinToString(",").toByteArray()).joinToString("") { "%02x".format(it) }

internal fun LocalState.imported(list: BackupList): Boolean {
    val rows = imports[list.id] ?: return false
    val version = list.version()
    return rows.any { it.contentVersion == version }
}

internal fun LocalState.identical(list: BackupList,matches: Map<String,String?>) =
    list.id !in foreignLists && lists[list.id]?.name == list.name &&
        items[list.id].orEmpty() == list.tracks.map { matches[it] }

class RestoreMerger(private val db: TingyuDatabase) {
    suspend fun apply(preview: RestorePreview,useBackupSettings: Boolean,
                      onProgress: suspend (Int) -> Unit = {}): RestoreResult = db.withTransaction {
        val b = preview.data
        val s = db.localState(b)
        if (s != preview.local) return@withTransaction RestoreResult.Stale
        val dao = db.backup()
        val ids = mutableMapOf<String,String>()
        for (t in b.tracks) {
            currentCoroutineContext().ensureActive()
            val key = preview.matches[t.id] ?: UUID.randomUUID().toString().also { newId ->
                db.library().put(TrackEntity(newId,null,t.title,t.artist,t.album,null,t.edition,
                    t.title.lowercase(),t.duration,t.digest,"unlinked"))
            }
            val old = s.tracks[key]
            if (old?.state == "unlinked" && old.contentDigest == null && t.digest != null)
                db.library().put(old.copy(contentDigest = t.digest))
            ids[t.id] = key
            dao.put(RestoreTrackEntity(b.sourceLibrary,t.id,key))
        }
        onProgress(20)
        for (f in b.favorites) db.playlist().add(f.copy(trackId = ids.getValue(f.trackId)))
        for (e in b.events) {
            val old = s.events[e.eventId]
            val merged = if (old == null) e.copy(trackId = ids.getValue(e.trackId),
                endedAt = e.endedAt ?: maxOf(b.exportedAt,e.qualifiedAt ?: e.startedAt))
            else old.copy(qualifiedAt = old.qualifiedAt ?: e.qualifiedAt,
                coveredMs = maxOf(old.coveredMs,e.coveredMs),durationMs = old.durationMs ?: e.durationMs,
                endedAt = old.endedAt?.let { maxOf(it,e.endedAt ?: 0,e.qualifiedAt ?: 0) })
            if (merged != old) db.history().put(merged)
        }
        onProgress(65)
        for (list in b.playlists) {
            if (s.imported(list)) continue
            val identical = s.identical(list,ids)
            val conflict = list.id in preview.copies
            val id = if (!identical && conflict) UUID.randomUUID().toString() else list.id
            if (!identical) {
                val name = if (conflict) list.conflictName() else list.name
                db.playlist().put(PlaylistEntity(id,name,1,System.currentTimeMillis()))
                db.playlist().insert(list.tracks.map { ids.getValue(it) }.distinct().mapIndexed { i,t ->
                    PlaylistItemEntity(id,i.toLong(),t)
                })
            }
            dao.put(PlaylistImportEntity(b.sourceLibrary,list.id,list.version(),id))
        }
        for ((name,value) in b.settings) {
            if (useBackupSettings || s.settings[name]?.customized != true) {
                val merged = if (name == "audio") {
                    val existing = local.tingyu.player.playback.AudioSettings.decode(s.settings[name]?.valueJson)
                    val portable = local.tingyu.player.playback.AudioSettings.decode(value)
                    existing.copy(gapless = portable.gapless, seconds = portable.seconds, normalize = portable.normalize).encode()
                } else value
                db.settings().put(SettingEntity(name,merged,true))
            }
        }
        Relinker(db).reconcile()
        onProgress(95)
        currentCoroutineContext().ensureActive()
        RestoreResult.Done
    }
}
