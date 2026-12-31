package local.tingyu.player.playback

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.ProbeActivity
import local.tingyu.player.AppContainer
import local.tingyu.player.history.track
import local.tingyu.player.db.MediaFileEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SessionQueueTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()
    @Test fun editAndRestart() {
        val app = ui.activity
        val ids = samples(app)
        val c = app.connection
        val state = c.state
        ui.runOnIdle { c.play(ids + ids.first(), 2, PlayMode.One) }
        await { state.value.isPlaying && state.value.queue.size == 3 }
        val queue = state.value.queue
        assertNotEquals(queue.first().id, queue.last().id)
        ui.runOnIdle { c.send(PlaybackCommand.Next) }
        await { state.value.entryId == queue.first().id }
        ui.runOnIdle { c.edit(QueueAction.Remove(queue.last().id)) }
        await { state.value.queue.size == 2 }
        assertEquals(queue.first().id, state.value.entryId)
        ui.runOnIdle { c.edit(QueueAction.Clear) }
        await { state.value.entryId == null && !state.value.wantsPlay }
        ui.runOnIdle { c.play(ids, 0, PlayMode.Ordered) }
        await { state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
    }

    @Test fun unreadableQueueStopsAfterOnePass() {
        val app = ui.activity
        samples(app)
        val db = (app.application as AppContainer).database
        val keys = listOf("gone-a","gone-b")
        // 不改设备文件。在隔离测试库中模拟扫描后两条内容 URI 都已失效。
        runBlocking {
            keys.forEachIndexed { i, id ->
                db.library().put(track(id))
                db.library().put(MediaFileEntity(id, "external_primary", Long.MAX_VALUE - i,
                    "content://media/external_primary/audio/media/${Long.MAX_VALUE - i}",
                    "gone.flac", null, 1200, 1, 1, "FLAC", null, null, null, null))
            }
        }
        val c = app.connection
        ui.waitForIdle()
        ui.runOnIdle { c.play(keys, 0, PlayMode.All) }
        await { c.state.value.let { it.queue.size == 2 && !it.wantsPlay && it.error != null } }
        assertEquals("gone-b", c.state.value.title)
        assertFalse(c.state.value.isPlaying)
    }
}
