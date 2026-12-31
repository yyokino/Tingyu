package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.MainActivity
import local.tingyu.player.library.ScanStatus
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SixTrackFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun playSixAndOpenSettings() {
        val model = ui.activity.model
        grant(ui.activity)
        await { model.state.value.scan.status == ScanStatus.Ready }
        val keys = model.state.value.files.values.filterNot { it.displayName.startsWith("Tingyu-") }.map { it.trackId }
        assertEquals(6,keys.size)
        val c = model.connection
        ui.runOnIdle { c.play(keys,0,PlayMode.Ordered) }
        for ((i,key) in keys.withIndex()) {
            if (i > 0) ui.runOnIdle { c.send(PlaybackCommand.Next) }
            await { c.state.value.let { s ->
                s.queue.find { it.id == s.entryId }?.key == key && s.isPlaying && s.positionMs > 300
            } }
            assertNull(c.state.value.error)
        }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("导出备份").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("选择备份并预览").assertExists()
        ui.onNodeWithText("联网查找缺失资料").performScrollTo().assertIsDisplayed()
    }
}
