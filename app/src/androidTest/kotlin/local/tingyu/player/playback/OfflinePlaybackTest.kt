package local.tingyu.player.playback

import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import local.tingyu.player.ProbeActivity
import local.tingyu.player.library.AudioAccess
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OfflinePlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()

    @Test fun pauseAfterNextUsesConfirmedPosition() {
        val app = ui.activity
        val items = samples(app)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Play(items)) }
        await { app.connection.state.value.isPlaying }
        val first = app.connection.state.value.entryId
        ui.runOnIdle { app.connection.send(PlaybackCommand.Next) }
        await {
            val state = app.connection.state.value
            state.isPlaying && state.entryId != first && state.positionMs >= 1200 &&
                app.trace.last.value.a.let { it.entryId == state.entryId && it.advancing }
        }
        val second = app.connection.state.value.entryId
        ui.onNodeWithText("暂停").performClick()
        await { !app.connection.state.value.wantsPlay && !app.trace.last.value.a.advancing }
        fun assertPausedPosition() {
            ui.waitForIdle()
            val paused = app.trace.last.value.a
            val shown = app.connection.state.value
            assertEquals(second, paused.entryId)
            assertEquals(second, shown.entryId)
            assertEquals("暂停后页面应显示通道确认的位置", paused.positionMs, shown.positionMs)
            ui.onNodeWithText("${shown.positionMs} / 200000 ms").assertExists()
        }
        assertPausedPosition()
        ui.runOnIdle { app.connection.send(PlaybackCommand.Seek(10_000)) }
        await { app.trace.last.value.a.positionMs in 9900..10100 }
        assertPausedPosition()
        ui.runOnIdle { app.connection.send(PlaybackCommand.Resume) }
        await { app.connection.state.value.let { it.isPlaying && it.positionMs > 10_300 } }
        ui.runOnIdle { app.connection.send(PlaybackCommand.Pause) }
        await { !app.connection.state.value.wantsPlay && !app.trace.last.value.a.advancing }
        assertPausedPosition()
    }

    @Test fun denyGrantPlayOffline() {
        val app = ui.activity
        assertFalse("请在新安装、尚未授予音频权限时执行", AudioAccess.granted(app))
        ui.onNodeWithText("重新授权").assertExists()
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(app.packageName, AudioAccess.permission)
        ui.onNodeWithText("刷新").performClick()
        ui.waitUntil(20_000) { app.rows.value.isNotEmpty() && app.connection.state.value.connected }
        ui.onNodeWithText("播放首曲").performClick()
        await { app.connection.state.value.isPlaying }
        val first = app.connection.state.value
        assertTrue(first.durationMs!! > 0)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Pause) }
        await { !app.connection.state.value.isPlaying }
        ui.runOnIdle { app.connection.send(PlaybackCommand.Seek(10_000)) }
        await { app.connection.state.value.positionMs in 9_000..11_000 }
        ui.runOnIdle { app.connection.send(PlaybackCommand.Next) }
        await { app.connection.state.value.entryId != first.entryId }
    }

    @Test fun reconnect() {
        val app = ui.activity
        val items = samples(app)
        val previous = app.connection.state.value.entryId
        ui.runOnIdle { app.connection.send(PlaybackCommand.Play(items)) }
        await { app.connection.state.value.let { it.isPlaying && it.entryId != previous && it.positionMs > 300 } }
        val before = app.connection.state.value
        ui.activityRule.scenario.recreate()
        val other = ui.activity
        await { other.connection.state.value.isPlaying }
        val after = other.connection.state.value
        assertEquals(before.entryId, after.entryId)
        assertTrue(after.positionMs >= before.positionMs)
        assertEquals(before.sessionId, after.sessionId)
        assertTrue(after.sessionId.isNotBlank())
        ui.runOnIdle { other.connection.send(PlaybackCommand.Pause) }
    }
}

internal fun await(predicate: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + 20_000
    while (!predicate()) {
        check(SystemClock.elapsedRealtime() < end) { "等待播放状态超时" }
        SystemClock.sleep(30)
    }
}
