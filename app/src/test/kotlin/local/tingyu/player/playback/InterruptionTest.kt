package local.tingyu.player.playback

import org.junit.Assert.*
import org.junit.Test

class InterruptionTest {
    private val a = FakeChannel()
    private val b = FakeChannel()
    private var elapsed = 0L
    private val engine = PlaybackCoordinator(a, b) { elapsed }
    private val entries = listOf("A", "B", "C").map { Entry(it, it, it, 200_000) }

    private fun overlap(ms: Long) {
        engine.start(entries, 0, 6000)
        a.position = 194_000
        engine.accept(PlaybackEvent.Tick)
        b.position = 1
        engine.accept(PlaybackEvent.Tick)
        a.position += ms
        b.position = ms
    }

    @Test fun elapsedDuringEndStopsBeforeLoadingSuccessor() {
        var clock = 9L
        val subject = PlaybackCoordinator(a,b) { clock++ }
        subject.start(entries,0,6000)
        subject.deadline = 10L
        subject.accept(PlaybackEvent.Ended(a.id,subject.transitionId))
        assertEquals("A",subject.current?.id)
        assertFalse(a.running || b.running || subject.wantsPlay)
    }

    @Test fun oneSecondWindowWithFortyMsTicks() {
        engine.start(entries,0,1000)
        for (at in 198800L..199600L step 40) {
            a.position = at
            if (b.running) b.position += 40
            engine.accept(PlaybackEvent.Tick)
        }
        assertEquals("B",engine.current?.id)
        assertTrue(a.running && b.running)
        assertTrue(a.level in .35f.. .45f)
    }

    @Test fun unrelatedEditPreservesFadeAndNewOrder() {
        overlap(2900)
        engine.remove("C")
        assertTrue(b.running)
        a.position += 200
        b.position += 200
        engine.accept(PlaybackEvent.Tick)
        assertEquals("B",engine.current?.id)
        assertEquals(3100L,engine.positionMs)
        assertEquals(listOf("A","B"),engine.queue.map { it.id })
    }

    @Test fun disablingFadeRestoresOverShortRamp() {
        overlap(2100)
        engine.accept(PlaybackEvent.Tick)
        engine.configure(0,true)
        assertEquals("A",engine.current?.id)
        assertTrue(a.level < 1f && b.level > 0f)
        a.position += 150
        engine.accept(PlaybackEvent.Tick)
        assertEquals(1f,a.level)
        assertFalse(b.running)
    }

    @Test fun timerAtCommit() {
        overlap(3000)
        val old = PlaybackEvent.Ended(a.id, engine.transitionId)
        engine.deadline = 10
        elapsed = 10
        engine.edit(QueueAction.Remove("C"))
        engine.accept(old)
        assertFalse(engine.wantsPlay || a.running || b.running)
        assertEquals("A", engine.current?.id)
        assertEquals(0, engine.commits)
    }

    @Test fun seekAndSkipEitherSide() {
        overlap(2900)
        engine.accept(PlaybackEvent.Tick)
        engine.accept(PlaybackEvent.Pause)
        engine.accept(PlaybackEvent.Skip(1))
        assertEquals("B", engine.current?.id)
        assertEquals(2900L, engine.positionMs)
        assertFalse(engine.wantsPlay)
    }

    @Test fun afterCommitSkipAndSeek() {
        overlap(3100)
        engine.accept(PlaybackEvent.Seek(8000))
        assertEquals("B", engine.current?.id)
        assertEquals(8000L, b.position)
        engine.accept(PlaybackEvent.Skip(1))
        assertEquals("C", engine.current?.id)
    }

    @Test fun playingFlagCannotHideFrozenIncomingClock() {
        overlap(1362)
        engine.accept(PlaybackEvent.Tick)
        val aGain = a.level
        a.position += 350
        engine.accept(PlaybackEvent.Tick)
        assertEquals(aGain,a.level)
        a.position += 700
        engine.accept(PlaybackEvent.Tick)
        assertNull(engine.incoming)
        assertEquals("A",engine.current?.id)
        assertEquals(1f,a.level)
        assertNotNull(engine.fallback)
    }

    @Test fun frozenIncomingAfterCommitNeverReturnsToA() {
        overlap(3100)
        engine.accept(PlaybackEvent.Tick)
        a.position += 1100
        engine.accept(PlaybackEvent.Tick)
        assertEquals("C",engine.current?.id)
        assertNotNull(engine.error)
    }

    @Test fun manualPauseDuringCall() {
        overlap(3000)
        engine.accept(PlaybackEvent.Interrupt)
        engine.accept(PlaybackEvent.Pause)
        engine.accept(PlaybackEvent.ResumeFocus)
        assertFalse(engine.wantsPlay || a.running || b.running)
    }

    @Test fun editAtMidpointKeepsIncomingPosition() {
        overlap(3100)
        engine.remove("A")
        assertEquals("B", engine.current?.id)
        assertEquals(3100L, engine.positionMs)
    }

    @Test fun repeatListCrossesBoundary() {
        engine.start(entries, 2, 6000, mode = PlayMode.All)
        a.position = 194_000
        engine.accept(PlaybackEvent.Tick)
        assertEquals("A", b.entry)
        b.position = 1
        engine.accept(PlaybackEvent.Tick)
        a.position += 3100
        b.position = 3100
        engine.accept(PlaybackEvent.Tick)
        assertEquals("A", engine.current?.id)
        assertEquals(3100L, engine.positionMs)
    }

    @Test fun endTimerKeepsRound() {
        engine.start(entries, 0, 0)
        val round = engine.round
        engine.stopAtEnd(true)
        engine.stopAtEnd(false)
        assertEquals(round, engine.round)
    }
}
