package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlayerFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun controlAcrossSurfaces() {
        val app = ui.activity
        grant(app)
        val c = app.model.connection
        ui.onNodeWithText("随机听歌").performClick()
        await { c.state.value.isPlaying && c.state.value.positionMs > 300 }
        val entry = c.state.value.entryId
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("暂停").performClick()
        await { !c.state.value.wantsPlay }
        val target = c.state.value.durationMs!! / 2
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        await { kotlin.math.abs(c.state.value.positionMs - target) < 1000 }
        val paused = c.state.value.positionMs
        ui.onNodeWithContentDescription("播放队列").performClick()
        ui.onNodeWithText("播放队列", substring = true).assertExists()
        assertEquals(entry, c.state.value.entryId)
        assertEquals(paused, c.state.value.positionMs)
        ui.onNodeWithContentDescription("关闭队列").performClick()
        ui.onNodeWithContentDescription("下一首").performClick()
        await { c.state.value.entryId != entry }
        ui.onNodeWithContentDescription("收起").performClick()
        ui.onNodeWithContentDescription("打开播放页").assertExists()
    }
}
