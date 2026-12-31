package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import local.tingyu.player.MainActivity
import local.tingyu.player.library.ScanStatus
import local.tingyu.player.metadata.*
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class CloudFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun startSample(size: Long = 13307719L, flag: String = "liveNetEase"): String {
        assumeTrue(InstrumentationRegistry.getArguments().getString(flag) == "true")
        val model = ui.activity.model
        grant(ui.activity)
        await { model.state.value.scan.status == ScanStatus.Ready }
        val file = model.state.value.files.values.single { it.bytes == size }
        assertEquals("未知",file.source(Field.Lyrics))
        ui.runOnIdle { model.connection.play(listOf(file.trackId),0,PlayMode.Ordered) }
        await { model.connection.state.value.isPlaying }
        return file.trackId
    }

    @Test fun matchLiveLyricsByName() {
        val id = startSample(25247977L,"liveKuGou")
        val model = ui.activity.model
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("歌词匹配").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("歌词匹配").performClick()
        ui.onNodeWithText("查询").performClick()
        ui.waitUntil(45000) { ui.onAllNodesWithText("确认歌曲版本").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("同步歌词",substring = true).assertExists()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("专辑封面").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("封面 · 补全").assertIsOn()
        ui.onNodeWithText("应用到本曲").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("校准").fetchSemanticsNodes().isNotEmpty() }
        val rows = runBlocking { model.app.database.metadata().choices(id) }
        assertEquals(setOf("cover","lyrics"),rows.map { it.field }.toSet())
        assertTrue(rows.all { it.manual && it.source == "kugou" })
        assertFalse(runBlocking { model.app.cloud.enabled.first() })
    }

    @Test fun pastedSongLinkFillsBoth() {
        val id = startSample()
        val model = ui.activity.model
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("歌词匹配").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("歌词匹配").performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performTextReplacement("https://music.163.com/#/song?id=65193")
        ui.onNodeWithText("查询").performClick()
        ui.waitUntil(30000) { ui.onAllNodesWithContentDescription("专辑封面").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("确认歌曲版本").assertExists()
        ui.onNodeWithText("应用到本曲").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("校准").fetchSemanticsNodes().isNotEmpty() }
        val choices = runBlocking { model.app.database.metadata().choices(id) }
        assertEquals(2,choices.count { it.sourceRef == "65193" && it.manual })
        assertFalse(runBlocking { model.app.cloud.enabled.first() })
    }

    @Test fun optInMatchesPlayingTrack() {
        val id = startSample()
        val model = ui.activity.model
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("自动匹配歌词和封面").performScrollTo().performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看歌词").performClick()
        ui.waitUntil(30000) { ui.onAllNodesWithText("校准").fetchSemanticsNodes().isNotEmpty() }
        await { model.state.value.files[id]?.source(Field.Cover) == "网易云" }
        val position = model.connection.state.value.positionMs
        await { model.connection.state.value.let { it.isPlaying && it.positionMs > position + 300 } }
        assertEquals(id,model.connection.state.value.queue.single().key)
        assertEquals("网易云",model.state.value.files[id]?.source(Field.Lyrics))
    }
}
