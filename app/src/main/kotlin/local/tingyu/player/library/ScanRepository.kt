package local.tingyu.player.library

import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.tingyu.player.db.*
import java.util.UUID

enum class ScanReason { First, Startup, Refresh }
enum class ScanStatus { Scanning, Ready, Empty, Denied, Offline, Failed }
data class ScanProgress(val status: ScanStatus, val processed: Int = 0)

class ScanRepository(private val db: TingyuDatabase, private val source: ScanSource,
                     private val afterScan: suspend (Boolean) -> Unit = {}) {
    private val dao = db.library()
    private val lock = Mutex()
    val filter = db.settings().observe("scan").map { ScanFilter.decode(it?.valueJson) }

    suspend fun setFilter(filter: ScanFilter) = lock.withLock {
        db.withTransaction {
            db.settings().put(SettingEntity("scan", filter.encode(), true))
            db.settings().put(SettingEntity("scanPending", "true", false))
        }
    }

    fun scan(reason: ScanReason): Flow<ScanProgress> = flow {
        lock.withLock {
            if (!source.granted()) throw SecurityException()
            emit(ScanProgress(ScanStatus.Scanning))
            val volumes = source.volumes()
            val offline = dao.knownVolumes() - volumes
            for (volume in offline) db.withTransaction {
                dao.files(volume).forEach { dao.state(it.trackId, "offline") }
            }
            val rules = filter.first()
            val pending = db.settings().observe("scanPending").first() != null
            var count = 0
            for (volume in volumes) {
                val previous = dao.cursor(volume)
                val version = source.version(volume)
                val upper = source.generation(volume)
                val old = dao.files(volume).associateBy { it.mediaId }
                val rebuild = previous != null && (previous.storeVersion != version || previous.generation > upper)
                val full = rebuild || reason != ScanReason.Startup || previous == null ||
                    pending || dao.hasOffline(volume)
                val seen = mutableSetOf<Long>()
                val staged = mutableListOf<MediaRow>()
                fun verify() {
                    if (!source.granted()) throw SecurityException()
                    if (volume !in source.volumes()) throw VolumeOffline()
                    check(source.version(volume) == version)
                }
                source.batches(volume, if (full) null else previous.generation, upper).collect { batch ->
                    verify()
                    val rows = batch.filter { it.generation <= upper && seen.add(it.id) }
                    if (rebuild) staged.addAll(rows)
                    else db.withTransaction {
                        for (row in rows) {
                            val file = old[row.id]
                            if (file != null && row.fingerprint != null &&
                                row.fingerprint != TrackIdentity.fingerprint(file)) {
                                dao.detach(file.trackId)
                                dao.state(file.trackId, "missing")
                                save(row, null, rules)
                            } else save(row, file, rules)
                        }
                    }
                    count += rows.size
                    emit(ScanProgress(ScanStatus.Scanning, count))
                }
                verify()
                // 核对期间若又有变更，不把越过本轮上界的行误判成删除。
                val stable = source.generation(volume) == upper
                db.withTransaction {
                    if (rebuild) {
                        check(stable)
                        val candidates = old.values.groupBy(TrackIdentity::fingerprint)
                        val copies = staged.groupingBy { it.fingerprint }.eachCount()
                        old.values.forEach { dao.detach(it.trackId); dao.state(it.trackId, "missing") }
                        val rebound = mutableSetOf<String>()
                        for (row in staged) {
                            val matches = row.fingerprint?.let { candidates[it] }.orEmpty()
                            val match = if (copies[row.fingerprint] == 1 && matches.size == 1) matches.single()
                                else matches.singleOrNull { it.displayName == row.filename && it.relativeDir == row.directory }
                            save(row, match?.takeIf { rebound.add(it.trackId) }, rules, rebind = true)
                        }
                    } else if (full && stable) {
                        for ((id, file) in old) if (id !in seen) dao.state(file.trackId, "missing")
                    }
                    verify()
                    dao.put(ScanCursorEntity(volume, version, upper, System.currentTimeMillis()))
                }
            }
            if (pending && volumes.isNotEmpty()) db.settings().finishFilter()
            if (volumes.isNotEmpty()) afterScan(reason != ScanReason.Startup)
            emit(ScanProgress(when {
                volumes.isEmpty() || offline.isNotEmpty() -> ScanStatus.Offline
                dao.countReady() == 0 -> ScanStatus.Empty
                else -> ScanStatus.Ready
            }, count))
        }
    }.catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        emit(ScanProgress(when (error) {
            is SecurityException -> ScanStatus.Denied
            is VolumeOffline -> ScanStatus.Offline
            else -> ScanStatus.Failed
        }))
    }

    private suspend fun save(row: MediaRow, file: MediaFileEntity?, rules: ScanFilter, rebind: Boolean = false) {
        if (row.fingerprint == null && file != null) {
            dao.state(file.trackId, "damaged")
            return
        }
        val id = file?.trackId ?: UUID.randomUUID().toString()
        val old = file?.let { dao.track(id) }
        val locked = if (old != null) dao.locked(id) else emptyList()
        val title = if ("title" in locked) old!!.title else row.title
        val state = when {
            row.fingerprint == null -> "damaged"
            !rules.allows(row) -> "filtered"
            else -> "ready"
        }
        val changed = file == null || file.generation != row.generation || file.bytes != row.bytes
        val refreshed = rebind || changed || file.mediaId != row.id || file.displayName != row.filename || file.relativeDir != row.directory
        val track = if (old != null && !refreshed) old.copy(state = state)
        else TrackEntity(id, old?.firstAddedAt ?: System.currentTimeMillis(), title,
            if ("artist" in locked) old?.artist else row.artist,
            if ("album" in locked) old?.album else row.album, row.albumArtist, old?.edition,
            title.lowercase(), row.durationMs, null, state)
        if (track != old) dao.put(track)
        if (refreshed) {
            dao.put(MediaFileEntity(id, row.volume, row.id, row.uri.toString(), row.filename, row.directory,
                row.bytes, row.generation, (file?.fileRevision ?: 0) + 1, row.format.ifBlank { null },
                null, null, null, TrackIdentity.evidence(row)))
        }
    }

    private class VolumeOffline : Exception()
}
