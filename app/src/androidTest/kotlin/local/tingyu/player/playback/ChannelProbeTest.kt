package local.tingyu.player.playback

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import local.tingyu.player.ProbeActivity
import local.tingyu.player.library.AudioAccess
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

internal fun samples(app: ProbeActivity): List<String> {
    if (!AudioAccess.granted(app)) {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(app.packageName, AudioAccess.permission)
    }
    InstrumentationRegistry.getInstrumentation().runOnMainSync { app.refresh() }
    val titles = listOf("Tingyu-440", "Tingyu-660")
    await { app.connection.state.value.connected && titles.all { title ->
        app.rows.value.any { it.title == title && it.durationMs == 200_000L }
    } }
    return titles.map { title ->
        app.rows.value.first { it.title == title && it.durationMs == 200_000L }.key
    }
}

class ChannelProbeTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()

    @Test fun overlapTrace() {
        val app = ui.activity
        val ids = samples(app)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Play(ids, overlapMs = 6000)) }
        await { app.connection.state.value.isPlaying }
        ui.runOnIdle { app.connection.send(PlaybackCommand.Seek(190_000)) }
        await { app.trace.last.value.b?.let { it.advancing && it.positionMs > 0 } == true }
        val start = app.trace.last.value
        val actualWindow = 200_000 - start.a.positionMs
        assertTrue("实际窗口 $actualWindow ms", actualWindow in 5000..6000)
        await { app.trace.last.value.commits == 1 }
        val mid = app.trace.last.value
        assertTrue(mid.a.positionMs in 196_600..197_600)
        assertTrue(kotlin.math.abs(mid.a.positionMs - start.a.positionMs - actualWindow / 2) <= 350)
        assertTrue(mid.b!!.positionMs in 2500..3500)
        assertTrue(mid.a.advancing && mid.b.advancing)
        assertTrue(mid.a.gain in 0.3f..0.55f && mid.b.gain in 0.45f..0.7f)
        await { app.connection.state.value.title == "Tingyu-660" }
        assertTrue(app.connection.state.value.positionMs in 2400..4000)
        await { app.trace.last.value.b == null }
        val end = app.trace.last.value
        assertEquals(1, end.commits)
        assertEquals("Tingyu-660", app.connection.state.value.title)
        // 两个输出时钟独立。检验 B 从真正启动以来的增量，不能假设启动延迟为零。
        assertEquals(mid.b.loadId, end.a.loadId)
        assertTrue("B 曲尾位置 ${end.a.positionMs} ms", end.a.positionMs in 5000..7000)
        val skew = (end.a.positionMs - start.b!!.positionMs) - actualWindow
        assertTrue("双路推进偏差 $skew ms", kotlin.math.abs(skew) <= 600)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Pause) }
    }
}
