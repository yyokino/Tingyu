package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import local.tingyu.player.MainActivity
import local.tingyu.player.library.AudioAccess
import local.tingyu.player.library.ScanStatus
import local.tingyu.player.playback.*
import org.junit.Assert.*
import kotlinx.coroutines.runBlocking
import local.tingyu.player.AppContainer
import local.tingyu.player.history.track
import local.tingyu.player.db.PlayEventEntity
import org.junit.Rule
import org.junit.Test

internal fun grant(app: MainActivity) {
    InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, AudioAccess.permission)
    InstrumentationRegistry.getInstrumentation().runOnMainSync { app.model.refresh() }
    await { app.model.state.value.randomEnabled && app.model.connection.state.value.connected }
}

class HomeFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun firstRunAndReturn() {
        val app = ui.activity
        val model = app.model
        ui.onNodeWithText("我的音乐").assertExists()
        ui.onNodeWithText("随机听歌").assertIsNotEnabled()
        assertTrue(model.state.value.recent.isEmpty())
        grant(app)
        ui.onNodeWithText("随机听歌").performClick()
        await { model.connection.state.value.isPlaying }
        val state = model.connection.state.value
        assertEquals(PlayMode.Shuffle, state.mode)
        assertEquals(model.state.value.ready.map { it.trackId }.toSet(), state.queue.map { it.key }.toSet())
        ui.onNodeWithText("全部音乐").performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        assertEquals(state.sessionId, model.connection.state.value.sessionId)
        ui.onNodeWithContentDescription("暂停").performClick()
        await { !model.connection.state.value.wantsPlay && model.state.value.recent.size == 1 }
    }

    @Test fun recentPreviewPlaysFullHistoryFromSelectedSong() {
        val app = ui.activity
        grant(app)
        val model = app.model
        await { model.state.value.scan.status == ScanStatus.Ready }
        val songs = model.state.value.ready.distinctBy { it.title }.take(4)
        assertEquals(4, songs.size)
        val db = model.app.database
        runBlocking {
            db.library().put(track("gone", "已移除").copy(state = "missing"))
            val history = songs.map { it.trackId } + listOf("gone", songs[0].trackId)
            history.forEachIndexed { i, id ->
                db.history().put(PlayEventEntity("recent-$i", id, 1000L - i, null, 2000, 200000, 800))
            }
        }
        await { model.state.value.recent.size == 5 }
        ui.onNodeWithText(songs[3].title).assertDoesNotExist()
        ui.onNodeWithText(songs[2].title).performClick()
        val c = model.connection
        await { c.state.value.isPlaying }
        try {
            assertEquals(songs[2].title, c.state.value.title)
            assertEquals(songs.map { it.trackId }, c.state.value.queue.map { it.key })
            ui.runOnIdle { c.send(PlaybackCommand.Next) }
            await { c.state.value.title == songs[3].title }
        } finally { ui.runOnIdle { c.send(PlaybackCommand.Pause) } }
    }

    @Test fun createPlaylistAndSearch() {
        grant(ui.activity)
        ui.onNodeWithText("新建").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("通勤")
        ui.onAllNodesWithText("添加")[0].performClick()
        ui.onNodeWithText("保存").performClick()
        ui.waitUntil(10000) { ui.activity.model.state.value.lists.isNotEmpty() }
        ui.onNodeWithText("通勤").performClick()
        ui.onNodeWithText("播放全部").performClick()
        await { ui.activity.model.connection.state.value.queue.size == 1 }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("搜索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Tingyu-440")
        val result = hasText("Tingyu-440") and hasAnyAncestor(hasScrollToIndexAction())
        ui.waitUntil(10000) { ui.onAllNodes(result).fetchSemanticsNodes().size == 1 }
        ui.onNode(result).assertIsDisplayed()
        ui.onNode(hasText("Tingyu-660") and hasAnyAncestor(hasScrollToIndexAction())).assertDoesNotExist()
        ui.onNodeWithContentDescription("清除").performClick()
    }

    @Test fun favoriteAndLastTrackRemainReachable() {
        val app = ui.activity
        grant(app)
        ui.onNodeWithText("全部音乐").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("收藏").fetchSemanticsNodes().size >= 4 }
        ui.onAllNodesWithContentDescription("收藏")[0].performClick()
        await { app.model.state.value.favorites.size == 1 }
        ui.onNodeWithText("Tingyu-660").performClick()
        await { app.model.connection.state.value.isPlaying }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("我的收藏").performClick()
        ui.onNodeWithContentDescription("取消收藏").performClick()
        await { app.model.state.value.favorites.isEmpty() }
        ui.onNodeWithText("点歌曲旁的爱心即可收藏").assertExists()
        ui.onNodeWithContentDescription("暂停").performClick()
    }

    @Test fun missingHistoryAndEmptySearch() {
        val app = ui.activity
        grant(app)
        val db = (app.application as AppContainer).database
        val title = "长标题".repeat(40)
        runBlocking {
            db.library().put(track("missing", title).copy(state = "missing"))
            db.history().put(PlayEventEntity("old", "missing", 1000, null, 2000, 200000, 800))
        }
        await { app.model.state.value.recent.firstOrNull()?.trackId == "missing" }
        ui.onNodeWithText("暂不可用").assertExists()
        ui.onNodeWithText(title).performClick()
        ui.onNodeWithText("歌曲详情").assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("搜索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("NoSuchSong123")
        ui.waitUntil(10000) { ui.onAllNodesWithText("没有找到相关歌曲").fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasSetTextAction()).assertTextContains("NoSuchSong123")
        ui.onNodeWithContentDescription("清除").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("")
    }
}
