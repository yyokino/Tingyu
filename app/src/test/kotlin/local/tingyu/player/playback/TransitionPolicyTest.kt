package local.tingyu.player.playback

import org.junit.Assert.*
import org.junit.Test

class TransitionPolicyTest {
    private val a = FakeChannel()
    private val b = FakeChannel()
    private var now = 0L
    private val engine = PlaybackCoordinator(a, b) { now }
    private val queue = listOf("A", "B", "C").map { Entry(it, it, it, 200_000) }

    private fun start() {
        engine.start(queue, 0, 6_000)
        tick(191_000)
        assertEquals("B", b.entry)
        assertFalse(b.running)
        assertEquals(0f, b.level)
        tick(194_000)
        tick(194_000, 1)
    }

    private fun tick(at: Long, other: Long = 0) {
        a.position = at
        b.position = other
        engine.accept(PlaybackEvent.Tick)
    }

    @Test fun midpointOnce() {
        start()
        tick(196_900, 2_900)
        assertEquals("A", engine.current?.id)
        assertEquals(1f, a.level + b.level, 0.0001f)
        val old = PlaybackEvent.Ended(a.id, engine.transitionId)
        tick(197_000, 3_000)
        assertEquals("B", engine.current?.id)
        assertEquals(3_000L, engine.positionMs)
        tick(197_100, 3_100)
        engine.accept(old)
        engine.accept(old)
        assertEquals("B", engine.current?.id)
        assertEquals(1, engine.commits)
        assertEquals(3_100L, engine.positionMs)
    }

    @Test fun sixSecondWindowKeepsRealIncomingClock() {
        start()
        tick(197_000, 3_000)
        assertEquals("B", engine.current?.id)
        assertEquals(3_000L, engine.positionMs)
        tick(200_000, 6_000)
        assertEquals("B", engine.current?.id)
        assertEquals(6_000L, engine.positionMs)
        assertEquals(1, engine.commits)
        assertFalse(a.running)
        assertTrue(b.running)
    }

    @Test fun seekBefore() {
        start()
        tick(196_900, 2_900)
        engine.accept(PlaybackEvent.Seek(42))
        assertEquals(42L, a.position)
        assertFalse(b.running)
    }

    @Test fun seekAfter() {
        start()
        a.position = 197_100
        b.position = 3_100
        engine.accept(PlaybackEvent.Seek(42))
        assertEquals(42L, b.position)
        assertFalse(a.running)
    }

    @Test fun timerWins() {
        start()
        val old = PlaybackEvent.Ended(a.id, engine.transitionId)
        engine.deadline = 10L
        now = 10L
        tick(197_000, 3_000)
        repeat(2) { engine.accept(old) }
        assertFalse(a.running || b.running || engine.wantsPlay)
        assertEquals("A", engine.current?.id)
        assertEquals(0, engine.commits)
    }

    @Test fun expiredBeforeTick() {
        start()
        val old = PlaybackEvent.Ended(a.id, engine.transitionId)
        engine.deadline = 10L
        now = 10L
        repeat(2) { engine.accept(old) }
        tick(197_000, 3_000)
        assertFalse(a.running || b.running)
        assertEquals("A", engine.current?.id)
    }

    @Test fun cancellingUnusedEndTimerKeepsFade() {
        start()
        tick(196_000, 2_000)
        engine.stopAtEnd(false)
        assertTrue(a.running && b.running)
        assertEquals(1f / 3, b.level, 0.001f)
    }

    @Test fun stalledCurrentSkipsForwardAfterCommit() {
        start()
        tick(197_000, 3_000)
        b.stalled = true
        engine.accept(PlaybackEvent.Tick)
        now = 1001
        engine.accept(PlaybackEvent.Tick)
        assertEquals("C", engine.current?.id)
        assertNotNull(engine.error)
    }

    @Test fun removePreload() {
        start()
        val old = PlaybackEvent.Ended(b.id, engine.transitionId)
        engine.remove("B")
        engine.accept(old)
        assertEquals("A", engine.current?.id)
        assertFalse(b.running)
        assertEquals(1f, a.level)
        assertEquals(listOf("A", "C"), engine.queue.map { it.id })
    }

    @Test fun shortOrUnknown() {
        assertEquals(0L, TransitionPolicy.windowMs(6000, 1999, 20000))
        assertEquals(0L, TransitionPolicy.windowMs(6000, 3000, null))
        assertEquals(1500L, TransitionPolicy.windowMs(6000, 3000, 4000))
    }

    @Test fun delayed() {
        engine.start(queue, 0, 6000)
        tick(194_000)
        tick(195_000)
        assertEquals(1f, a.level)
        tick(196_000, 10)
        tick(198_000, 2010)
        assertEquals("B", engine.current?.id)
        assertEquals(0.5f, b.level, 0.001f)
    }

    @Test fun tooLate() {
        engine.start(queue, 0, 6000)
        tick(194_000)
        tick(199_100, 20)
        assertEquals(1f, a.level)
        assertFalse(b.running)
        assertEquals("A", engine.current?.id)
    }

    @Test fun freezeAndManualPause() {
        start()
        tick(196_000, 2_000)
        val gain = b.level
        engine.accept(PlaybackEvent.Interrupt)
        now += 10_000
        engine.accept(PlaybackEvent.Tick)
        assertEquals(gain, b.level)
        assertFalse(a.running || b.running)
        engine.accept(PlaybackEvent.Pause)
        engine.accept(PlaybackEvent.ResumeFocus)
        assertFalse(a.running || b.running)
    }

    @Test fun stopAtEndOverRepeat() {
        engine.start(queue, 0, 6000)
        engine.repeatOne = true
        engine.stopAtEnd(true)
        tick(199_000)
        engine.accept(PlaybackEvent.Ended(a.id, engine.transitionId))
        assertFalse(engine.wantsPlay || b.running)
        assertEquals("A", engine.current?.id)
    }

    @Test fun stopAtEndOverDecoderError() {
        engine.start(queue, 0, 0)
        engine.stopAtEnd(true)
        a.failed = true
        engine.accept(PlaybackEvent.Tick)
        assertFalse(engine.wantsPlay)
        assertEquals("A", engine.current?.id)
        assertNotNull(engine.error)
    }
}
