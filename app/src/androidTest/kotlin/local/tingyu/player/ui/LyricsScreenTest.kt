package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.await
import local.tingyu.player.playback.PlaybackCommand
import local.tingyu.player.library.ScanStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LyricsScreenTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun switchWhileReading() {
        val model = ui.activity.model
        grant(ui.activity)
        await { model.state.value.scan.status == ScanStatus.Ready }
        val files = model.state.value.files.values
        val first = files.single { it.bytes == 18159297L }.trackId
        val second = files.single { it.bytes == 13307719L }.trackId
        ui.runOnIdle { model.connection.play(listOf(first,second),0,local.tingyu.player.playback.PlayMode.Ordered) }
        await { model.connection.state.value.isPlaying }
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        ui.onNodeWithText("提前").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("+100 ms").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("下一首").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("搜索歌词").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("+100 ms").assertDoesNotExist()
        ui.onNodeWithText("搜索歌词").performClick()
        ui.onNodeWithText("重新匹配").assertExists()
        ui.onNodeWithText("粘贴歌词").performScrollTo().performClick()
        val editor = ui.onNodeWithText("LRC 或纯文本")
        editor.performTextInput("https://music.163.com/#/song?id=65927")
        ui.onNodeWithText("打开歌曲链接").assertExists()
        val preview = ui.onNode(hasText("预览歌词") and hasAnyAncestor(isDialog()))
        preview.assertIsNotEnabled()
        editor.performTextReplacement("[00:01]测试甲\n[00:03]测试乙")
        preview.performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("0:03  测试乙").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(false,runBlocking { model.app.database.library().locked(second).contains("lyrics") })
        ui.onNodeWithText("使用这份歌词").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("已更新歌词").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("测试乙").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("暂停").performClick()
        await { !model.connection.state.value.isPlaying }
        ui.runOnIdle { model.connection.send(PlaybackCommand.Seek(15000L)) }
        await { model.connection.state.value.positionMs == 15000L }
        ui.onNodeWithText("校准").performClick()
        ui.onNodeWithText("取消").assertExists()
        ui.onNodeWithText("测试乙").performClick()
        ui.onNodeWithText("重置").assertExists()
        await { runBlocking { model.lyrics.offset(second).first() != 0L } }
        assertEquals(-12000L,runBlocking { model.lyrics.offset(second).first() })
        assertEquals(15000L,model.connection.state.value.positionMs)
        assertEquals(100L,runBlocking { model.lyrics.offset(first).first() })
    }
}
