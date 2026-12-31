package local.tingyu.player.playback

import org.junit.Assert.*
import org.junit.Test

class QueuePolicyTest {
    private val items = listOf("A","A","B").mapIndexed { i, key -> Entry("e$i", key, key, 2000) }
    private val queue = QueueState(items, items, "e2")

    @Test fun searchInsertsAfterCurrentInBothOrdersAndRejectsStaleTracks() {
        val shuffled = queue.copy(order = listOf(items[1], items[2], items[0]), mode = PlayMode.Shuffle)
        val hit = Entry("new", "C", "C", 2000)
        val result = QueuePolicy.search(shuffled, hit, setOf("A", "B", "C")) { error("已有队列") }
        assertEquals(listOf("e1","e2","new","e0"), result.order.map { it.id })
        assertEquals(listOf("e0","e1","e2","new"), result.base.map { it.id })
        assertEquals(PlayMode.Shuffle, result.mode)
        assertEquals("new", result.currentId)
        val again = QueuePolicy.search(result, hit.copy(id = "ignored"), setOf("B", "C")) { error("已有队列") }
        assertEquals(listOf("e2","new"), again.order.map { it.id })
        assertEquals("new", again.currentId)
    }

    @Test fun manualSearchWrapOnlyLeavesNaturalOrderedEndUnchanged() {
        val hit = items.last()
        val result = QueuePolicy.search(queue, hit, setOf("A","B")) { error("已有队列") }
        assertTrue(QueuePolicy.reduce(result, QueueAction.Next(true)).ended)
        val first = QueuePolicy.reduce(result, QueueAction.Next(false))
        assertEquals("e0", first.currentId)
        assertEquals("e2", QueuePolicy.reduce(first, QueueAction.Previous).currentId)
        assertEquals("e2", QueuePolicy.reduce(queue, QueueAction.Next(false)).currentId)
    }

    @Test fun searchFallsBackIfOldQueueOnlyContainsHit() {
        val other = Entry("other", "D", "D", 2000)
        val result = QueuePolicy.search(queue, items.first(), setOf("A","D")) { listOf(other, items.first()) }
        assertEquals(listOf("D","A"), result.order.map { it.key })
        assertEquals("e0", result.currentId)
    }

    @Test fun removingTrackDropsAllCopiesAndKeepsPauseOrClearsLast() {
        val engine = PlaybackCoordinator(FakeChannel(), FakeChannel()) { 0 }
        engine.start(items, 0, 0)
        engine.accept(PlaybackEvent.Pause)
        engine.edit(QueueAction.Exclude(setOf("A")))
        assertEquals(listOf(items.last()), engine.queue)
        assertEquals(engine.queue, engine.state.base)
        assertEquals("e2", engine.current?.id)
        assertFalse(engine.wantsPlay)
        engine.edit(QueueAction.Exclude(setOf("B")))
        assertNull(engine.current)
        assertTrue(engine.queue.isEmpty())
    }

    @Test fun removedUnrelatedSongKeepsCurrentDecoderPosition() {
        val a = FakeChannel()
        val engine = PlaybackCoordinator(a, FakeChannel()) { 0 }
        engine.start(items, 2, 0)
        a.position = 1234
        engine.edit(QueueAction.Exclude(setOf("A")))
        assertEquals(1234L, engine.positionMs)
        assertTrue(engine.wantsPlay)
        assertEquals(listOf("e2"), engine.queue.map { it.id })
    }

    @Test fun repeatAndShuffle() {
        fun next(mode: PlayMode, natural: Boolean) =
            QueuePolicy.reduce(queue.copy(mode = mode), QueueAction.Next(natural))
        assertEquals("e2", next(PlayMode.One, true).currentId)
        assertEquals("e0", next(PlayMode.One, false).currentId)
        assertEquals("e0", next(PlayMode.All, true).currentId)
        assertTrue(next(PlayMode.Ordered, true).ended)
        repeat(20) {
            val shuffled = next(PlayMode.Shuffle, true)
            assertEquals("A", shuffled.order.first().key)
            assertEquals(items.toSet(), shuffled.order.toSet())
            val restored = QueuePolicy.reduce(shuffled, QueueAction.Mode(PlayMode.Ordered))
            assertEquals(items, restored.order)
            assertEquals(shuffled.currentId, restored.currentId)
        }
    }

    @Test fun editDuplicate() {
        val moved = QueuePolicy.reduce(queue, QueueAction.Move("e2","e0"))
        val edited = QueuePolicy.reduce(moved, QueueAction.Remove("e0"))
        assertEquals(listOf("e2","e1"), edited.order.map { it.id })
        assertEquals("e1", QueuePolicy.reduce(edited, QueueAction.Remove("e2")).currentId)
        assertSame(edited, QueuePolicy.reduce(edited, QueueAction.Move("e0","e2")))
    }

    @Test fun zeroLengthStreamsCannotSpinInRepeatModes() {
        for (mode in listOf(PlayMode.One, PlayMode.All, PlayMode.Shuffle)) {
            val a = FakeChannel()
            val engine = PlaybackCoordinator(a, FakeChannel()) { 0 }
            engine.start(items, 0, 0, mode = mode)
            repeat(items.size) {
                a.ended = true
                engine.accept(PlaybackEvent.Tick)
            }
            assertFalse(mode.name, engine.wantsPlay)
            assertEquals(items.size.toLong(), a.id)
            assertNotNull(engine.error)
        }
    }

    @Test fun validShortTrackStillRepeats() {
        val a = FakeChannel()
        val engine = PlaybackCoordinator(a, FakeChannel()) { 0 }
        engine.start(listOf(items.first().copy(durationMs = 80)), 0, 0, mode = PlayMode.One)
        a.position = 80
        a.ended = true
        engine.accept(PlaybackEvent.Tick)
        assertTrue(engine.wantsPlay)
        assertEquals(2L, a.id)
        assertNull(engine.error)
    }

    @Test fun allDamaged() {
        val a = FakeChannel()
        val engine = PlaybackCoordinator(a, FakeChannel()) { 0 }
        engine.start(items, 2, 0, mode = PlayMode.All)
        a.failed = true
        repeat(8) { engine.accept(PlaybackEvent.Tick) }
        assertFalse(engine.wantsPlay)
        assertEquals(3L, a.id)
        assertNotNull(engine.error)
    }

    @Test fun pauseBeforeTransitionTick() {
        val a = FakeChannel()
        val engine = PlaybackCoordinator(a, FakeChannel()) { 0 }
        engine.start(items, 0, 0)
        a.entry = "e1"
        a.position = 100
        engine.accept(PlaybackEvent.Pause)
        engine.accept(PlaybackEvent.Tick)
        assertEquals("e1", engine.state.currentId)
        assertEquals(100L, engine.positionMs)
        assertFalse(engine.wantsPlay)
    }
}
