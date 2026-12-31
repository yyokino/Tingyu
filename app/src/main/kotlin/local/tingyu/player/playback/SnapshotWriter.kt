package local.tingyu.player.playback

import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import local.tingyu.player.db.*
import local.tingyu.player.history.HistoryChange

data class Checkpoint(val seq: Long, val queue: QueueState, val positionMs: Long,
                      val eventId: String?, val changes: List<HistoryChange>)

data class SessionSnapshot(val seq: Long, val queue: QueueState, val positionMs: Long,
                           val event: HistoryChange?) {
    val wantsPlay get() = false
}

// 服务重建与最后一次暂停共用同一条写入队列，恢复请求也排在已冻结的写入之后。
class SnapshotWriter(private val db: TingyuDatabase) {
    private val jobs = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    val failed = MutableStateFlow(false)

    init {
        CoroutineScope(Dispatchers.IO).launch {
            for (job in jobs) job()
        }
    }

    fun close() { jobs.close() }

    fun enqueue(checkpoint: Checkpoint) {
        jobs.trySend {
            try {
                save(checkpoint)
                failed.value = false
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failed.value = true
            }
        }.getOrThrow()
    }

    suspend fun restore(): SessionSnapshot? {
        val result = CompletableDeferred<SessionSnapshot?>()
        jobs.send {
            try {
                val restored = db.withTransaction {
                    val snapshot = db.session().restore()
                    val history = db.history()
                    for (event in history.unfinished()) {
                        if (event.eventId == snapshot?.event?.event?.eventId) continue
                        history.put(event.copy(endedAt = System.currentTimeMillis()))
                        if (event.durationMs != null) history.clearRanges(event.eventId)
                    }
                    snapshot
                }
                result.complete(restored)
            } catch (e: Exception) { result.completeExceptionally(e) }
        }
        return result.await()
    }

    private suspend fun save(c: Checkpoint) = db.withTransaction {
        val dao = db.session()
        val old = dao.snapshot()
        if (old != null && old.seq >= c.seq) return@withTransaction
        val q = c.queue
        val current = q.order.getOrNull(q.index)
        require(c.positionMs >= 0 && (current != null ||
            (q.currentId == null && q.order.isEmpty() && c.positionMs == 0L && c.eventId == null)))
        val history = db.history()
        for ((event, ranges) in c.changes) {
            history.put(event)
            history.clearRanges(event.eventId)
            history.insertRanges(ranges.map { HeardRangeEntity(event.eventId, it.startMs, it.endMs) })
        }
        if (c.eventId != null) require(dao.event(c.eventId).trackId == current?.key)
        if (old?.queueRevision != q.revision) {
            if (dao.searchWrap() != q.searchWrap) {
                db.settings().put(SettingEntity("searchWrap", q.searchWrap.toString(), false))
            }
            val positions = q.base.mapIndexed { i, item -> item.id to i.toLong() }.toMap()
            require(positions.size == q.base.size && positions.size == q.order.size)
            dao.unlink()
            dao.clear()
            dao.insert(q.order.mapIndexed { i, e ->
                QueueEntryEntity(e.id, e.key, positions.getValue(e.id), i.toLong())
            })
        }
        dao.put(SessionSnapshotEntity(1, c.seq, q.revision, q.currentId, c.eventId, c.positionMs,
            q.mode.name.lowercase()))
    }
}
