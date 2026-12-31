package local.tingyu.player.playback

import android.os.SystemClock
import local.tingyu.player.history.*

internal class SessionRecorder(private val engine: PlaybackCoordinator, private val writer: SnapshotWriter) {
    private val history = HistoryRecorder()
    private val pending = mutableMapOf<String, HistoryChange>()
    private var seq = 0L
    private var lastWrite = 0L
    private var lastRound = 0L
    private var previousId: String? = null
    private var playing = false
    private var position = 0L
    private var revision = 0L

    fun restore(snapshot: SessionSnapshot) {
        seq = snapshot.seq
        previousId = snapshot.queue.currentId
        revision = snapshot.queue.revision
        lastRound = engine.round
        position = snapshot.positionMs
        snapshot.event?.let { history.resume(checkNotNull(previousId), position, it) }
    }

    fun sample(force: Boolean = false, seek: Boolean = false) {
        engine.syncCurrent()
        val current = engine.current?.id
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        var important = force || lastRound != engine.round || revision != engine.revision ||
            playing != engine.wantsPlay || (!engine.wantsPlay && position != engine.positionMs)
        fun add(changes: List<HistoryChange>) {
            for (change in changes) pending[change.event.eventId] = change
            if (changes.isNotEmpty()) important = true
        }
        if (current == previousId && lastRound != engine.round) add(history.finishExcept(emptySet(), now))
        val samples = listOfNotNull(engine.outgoing, engine.incoming)
        val live = samples.map { it.entryId }.toMutableSet()
        if (current != null) live.add(current)
        add(history.finishExcept(live, now))
        if (seek && current != null) history.seek(current, engine.positionMs)
        for (sample in samples) {
            val entry = engine.queue.firstOrNull { it.id == sample.entryId } ?: continue
            val before = history.current(entry.id)
            val changes = history.record(sample.copy(trackId = entry.key,
                durationMs = sample.durationMs ?: entry.durationMs), now)
            for (change in changes) {
                if (before == null || change.event.qualifiedAt != before.event.qualifiedAt) important = true
                pending[change.event.eventId] = change
            }
        }
        if (engine.ended) add(history.finishExcept(emptySet(), now))
        previousId = current
        lastRound = engine.round
        revision = engine.revision
        position = if (current == null) 0 else engine.positionMs
        playing = engine.wantsPlay
        if (important || (playing && elapsed - lastWrite >= 5000)) {
            writer.enqueue(Checkpoint(++seq, engine.state, position,
                history.current(current)?.event?.eventId, pending.values.toList()))
            pending.clear()
            lastWrite = elapsed
        }
    }
}
