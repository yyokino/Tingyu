package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import local.tingyu.player.MainActivity
import local.tingyu.player.library.ScanStatus
import local.tingyu.player.metadata.Field
import local.tingyu.player.metadata.SourceRef
import local.tingyu.player.playback.*
import org.junit.Rule
import org.junit.Test

class CantoneseLyricsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) {
        ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun openLyrics() {
        val model = ui.activity.model
        grant(ui.activity)
        await { model.state.value.scan.status == ScanStatus.Ready }
        val ids = listOf("Tingyu-440", "Tingyu-660").map { name ->
            model.state.value.ready.first { it.title == name }.trackId
        }
        runBlocking {
            model.app.choices.choose(ids[0], Field.Lyrics, SourceRef(
                "[00:00]你好世界\n[00:00]Hello world\n[00:05]明天会更好\n[00:09]我哋喺度"))
            model.app.choices.choose(ids[1], Field.Lyrics, SourceRef("天气很好\n太阳出来了"))
        }
        val c = model.connection
        ui.runOnIdle { c.play(ids, 0, PlayMode.Ordered) }
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        await { !c.state.value.wantsPlay }
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        waitFor("你好世界")
    }

    @Test fun toggleSeekAndSwitch() {
        openLyrics()
        waitFor("音译")
        ui.onNodeWithText("nei hou sai gaai").assertDoesNotExist()
        ui.onNodeWithText("音译").performClick()
        waitFor("nei hou sai gaai")
        ui.onNodeWithText("Hello world").assertExists()
        ui.onNodeWithText("ming tin wui gang hou").performClick()
        val c = ui.activity.model.connection
        await { c.state.value.positionMs == 5000L }
        ui.onNodeWithText("ming tin wui gang hou").assertIsSelected()
        ui.onNodeWithContentDescription("下一首").performClick()
        waitFor("天气很好")
        ui.onNodeWithText("音译").assertDoesNotExist()
        ui.onNodeWithText("nei hou sai gaai").assertDoesNotExist()
        ui.onNodeWithContentDescription("上一首").performClick()
        waitFor("nei hou sai gaai")
        ui.onNodeWithText("音译").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("nei hou sai gaai").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Hello world").assertExists()
    }

    @Test fun activeLineFollowsPlaybackAcrossPageBoundary() {
        openLyrics()
        val model = ui.activity.model
        val id = model.state.value.ready.first { it.title == "Tingyu-440" }.trackId
        val lines = (0 until 12).joinToString("\n") { "[00:0${it / 4}.${(it % 4 * 25).toString().padStart(2, '0')}]我哋喺度 $it" }
        ui.runOnIdle { model.connection.send(PlaybackCommand.Seek(0)) }
        await { model.connection.state.value.positionMs == 0L }
        runBlocking {
            model.app.choices.choose(id, Field.Lyrics,
                SourceRef("$lines\n[00:04]明天会更好\n[00:15]天气很好"))
        }
        waitFor("我哋喺度 0")
        waitFor("音译")
        ui.onNodeWithText("音译").performClick()
        waitFor("ngo dei hai dou 0")
        ui.onNodeWithText("ngo dei hai dou 0").assertIsSelected()
        ui.onNodeWithContentDescription("播放").performClick()
        ui.waitUntil(12000) {
            ui.onAllNodes(hasText("ming tin wui gang hou") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("暂停").performClick()
        ui.onNodeWithText("明天会更好").assertIsSelected().assertIsDisplayed()
        ui.onNodeWithText("ming tin wui gang hou").assertIsSelected().assertIsDisplayed()
    }

    @Test fun languageOverrideForPlainTextStaysWithOneTrack() {
        openLyrics()
        ui.onNodeWithContentDescription("下一首").performClick()
        waitFor("天气很好")
        ui.onNodeWithText("语种").performClick()
        ui.onNodeWithText("粤语").performClick()
        waitFor("音译")
        ui.onNodeWithText("音译").performClick()
        waitFor("tin hei han hou")
        ui.onNodeWithText("校准").assertDoesNotExist()
        ui.onNodeWithContentDescription("上一首").performClick()
        waitFor("nei hou sai gaai")
        ui.onNodeWithText("语种").performClick()
        ui.onNodeWithText("非粤语").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("音译").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithContentDescription("下一首").performClick()
        waitFor("tin hei han hou")
        ui.onNodeWithText("语种").performClick()
        ui.onNodeWithText("自动识别").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("音译").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("天气很好").assertExists()
    }

    @Test fun sameSongReplacementRebuildsPronunciation() {
        openLyrics()
        waitFor("音译")
        ui.onNodeWithText("音译").performClick()
        waitFor("nei hou sai gaai")
        val model = ui.activity.model
        val id = model.state.value.ready.first { it.title == "Tingyu-440" }.trackId
        runBlocking {
            model.app.choices.choose(id, Field.Lyrics, SourceRef(
                "[00:00]天氣很好\n[00:05]我哋喺度\n[00:09]你好，早晨"))
        }
        waitFor("tin hei han hou")
        ui.onNodeWithText("nei hou sai gaai").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        waitFor("tin hei han hou")
        ui.onNodeWithText("音译").assertIsSelected()
        ui.onNodeWithText("提前").performClick()
        waitFor("+100 ms")
        ui.onNodeWithText("ngo dei hai dou").performClick()
        await { model.connection.state.value.positionMs == 4900L }
        ui.onNodeWithText("ngo dei hai dou").assertIsSelected()
    }
}
