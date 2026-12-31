package local.tingyu.player.history

import java.time.*
import local.tingyu.player.playback.ChannelSample
import org.junit.Assert.*
import org.junit.Test

class HistoryRecorderTest {
    private val recorder = HistoryRecorder()
    private fun sample(ms: Long, id: String = "A", playing: Boolean = true, gain: Float = 1f,
                       duration: Long? = 200000) =
        ChannelSample(1, id, ms, playing, gain, true, durationMs = duration, trackId = "t$id")

    @Test fun qualifyOnce() {
        recorder.record(sample(0), 0)
        val start = recorder.record(sample(99000), 1).single().event
        assertEquals(99000L, start.coveredMs)
        assertNull(start.qualifiedAt)
        recorder.seek("A", 0)
        recorder.record(sample(20000), 2)
        recorder.seek("A", 99000)
        val reached = recorder.record(sample(100000), 3).single().event
        assertEquals(100000L, reached.coveredMs)
        assertEquals(3L, reached.qualifiedAt)
        recorder.record(sample(100000, playing = false), 4)
        recorder.record(sample(100000), 5)
        val resumed = recorder.record(sample(100500), 6).single().event
        assertEquals(start.eventId, resumed.eventId)
        assertEquals(3L, resumed.qualifiedAt)
    }

    @Test fun twoChannelsAndUnknownLength() {
        assertTrue(recorder.record(sample(0, gain = 0f), 0).isEmpty())
        assertTrue(recorder.record(sample(0, "B", false), 0).isEmpty())
        recorder.record(sample(0, duration = null), 1)
        recorder.record(sample(0, "B"), 1)
        val a = recorder.record(sample(6000, duration = null), 2).single()
        val b = recorder.record(sample(4000, "B"), 2).single()
        assertNotEquals(a.event.eventId, b.event.eventId)
        assertNull(a.event.qualifiedAt)
        assertEquals(3L, recorder.record(sample(6000, duration = 10000), 3).single().event.qualifiedAt)
    }

    @Test fun mondayBoundary() {
        val local = ZonedDateTime.parse("2026-03-02T00:00:00+08:00[Asia/Shanghai]")
        val week = RankingPeriod.Week.bounds(local)
        assertEquals(local.toInstant().toEpochMilli(), week.first)
        assertEquals(7 * 86400000L, week.second - week.first)
        assertEquals(31 * 86400000L, RankingPeriod.Month.bounds(local).let { it.second - it.first })
    }
}
