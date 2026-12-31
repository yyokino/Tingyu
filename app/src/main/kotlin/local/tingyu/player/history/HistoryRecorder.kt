package local.tingyu.player.history

import java.util.UUID
import local.tingyu.player.db.PlayEventEntity
import local.tingyu.player.playback.ChannelSample

data class HistoryChange(val event: PlayEventEntity, val ranges: List<HeardRange>)

class HistoryRecorder {
    private data class Anchor(val ms: Long, val advancing: Boolean)
    private val anchors = mutableMapOf<String, Anchor>()
    private val active = mutableMapOf<String, HistoryChange>()

    fun current(id: String?) = active[id]
    fun seek(id: String, position: Long) {
        anchors[id] = Anchor(position, anchors[id]?.advancing == true)
    }

    fun resume(id: String, position: Long, change: HistoryChange) {
        active[id] = change
        anchors[id] = Anchor(position, false)
    }

    fun record(sample: ChannelSample, atUtcMs: Long): List<HistoryChange> {
        val id = sample.entryId
        if (id.isEmpty() || sample.trackId.isEmpty()) return emptyList()
        val advancing = sample.advancing && sample.gain > 0 && !sample.failed
        val prev = anchors.put(id, Anchor(sample.positionMs, advancing))
        val old = active[id]
        val duration = sample.durationMs?.takeIf { it > 0 } ?: old?.event?.durationMs
        val end = minOf(sample.positionMs, duration ?: Long.MAX_VALUE)
        val audible = prev != null && prev.advancing && prev.ms < end
        if (!audible && (old == null || duration == old.event.durationMs)) return emptyList()
        val event = old?.event ?: PlayEventEntity(UUID.randomUUID().toString(), sample.trackId,
            atUtcMs, null, null, duration, 0)
        val intervals = old?.ranges.orEmpty() + if (audible) listOf(HeardRange(prev.ms, end)) else emptyList()
        val ranges = mutableListOf<HeardRange>()
        for (part in intervals.sortedBy { it.startMs }) {
            val limit = minOf(part.endMs, duration ?: Long.MAX_VALUE)
            if (limit <= part.startMs) continue
            val last = ranges.lastOrNull()
            if (last != null && part.startMs <= last.endMs)
                ranges[ranges.lastIndex] = HeardRange(last.startMs, maxOf(limit, last.endMs))
            else ranges += HeardRange(part.startMs, limit)
        }
        val covered = HeardRanges.coveredMs(ranges)
        val qualified = event.qualifiedAt ?: atUtcMs.takeIf { duration != null && covered >= duration - covered }
        val change = HistoryChange(event.copy(coveredMs = covered, durationMs = duration, qualifiedAt = qualified), ranges)
        active[id] = change
        return listOf(change)
    }

    fun finishExcept(live: Set<String>, now: Long): List<HistoryChange> {
        anchors.keys.retainAll(live)
        return (active.keys - live).map { id ->
            val old = active.remove(id)!!
            HistoryChange(old.event.copy(endedAt = now), if (old.event.durationMs == null) old.ranges else emptyList())
        }
    }
}
