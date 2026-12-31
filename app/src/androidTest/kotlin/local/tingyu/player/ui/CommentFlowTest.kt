package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import local.tingyu.player.MainActivity
import local.tingyu.player.comments.*
import local.tingyu.player.db.SettingEntity
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class CommentFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun visible(text: String) {
        ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun cleanOnlyAfterConfirmationKeepsVideoChoice() {
        val app = ui.activity.model.app
        val cache = app.comments.cache
        val target = CommentTarget(CommentSite.Bili,"BV1De411p77r","示例","视频",aid=243082173)
        val track = local.tingyu.player.history.track("test")
        runBlocking {
            app.comments.choose(track.trackId,target)
            val page = CommentPage(CommentSort.Hot,listOf(SongComment("1","昵称","测试",1,0,0)))
            cache.put(target,CommentSnapshot(1L,page),cache.epoch)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        val clear = ui.onNodeWithText("清理评论")
        clear.performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("取消").performClick()
        assertTrue(runBlocking { cache.size() } > 0)
        clear.performClick()
        ui.onNodeWithText("清理").performClick()
        await { runBlocking { cache.size() } == 0L }
        assertEquals(target,runBlocking { app.comments.bound(track,CommentSite.Bili) })
    }

    @Test fun playerOpensCommentsDirectlyAndReadingStaysOnSelectedSong() {
        grant(ui.activity)
        val model = ui.activity.model
        val c = model.connection
        ui.onNodeWithText("随机听歌").performClick()
        await { c.state.value.isPlaying }
        val state = c.state.value
        val id = state.queue.single { it.id == state.entryId }.key
        val net = CommentTarget(CommentSite.NetEase,"187","原版","示例")
        val bili = CommentTarget(CommentSite.Bili,"BV1De411p77r","现场视频","演出",aid = 123L)
        val cache = CommentCache(File(model.app.cacheDir,"comments"))
        runBlocking {
            for (target in listOf(net,bili)) {
                model.app.database.settings().put(SettingEntity("comment.${target.site}.$id",Gson().toJson(target),false))
                for (sort in listOf(CommentSort.Hot,CommentSort.Latest)) {
                    val text = target.title + sort.label
                    val row = SongComment("123","示例用户",text,1L,99,0)
                    cache.put(target,CommentSnapshot(System.currentTimeMillis(),CommentPage(sort,listOf(row))),cache.epoch)
                }
            }
        }
        try {
            ui.onNodeWithContentDescription("打开播放页").performClick()
            ui.onNodeWithContentDescription("查看评论").assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
            visible("原版热门")
            ui.onNodeWithText("最新").performClick()
            visible("原版最新")
            ui.onNodeWithText("B 站").performClick()
            visible("现场视频热门")
            ui.onNodeWithText("登录 B 站").performClick()
            ui.onNodeWithText("在听屿内登录").assertExists()
            ui.onNodeWithText("取消").performClick()
            ui.onNodeWithText("更换").performClick()
            ui.onNodeWithText("登录 B 站").assertIsDisplayed()
            ui.onNodeWithText("去 B 站搜索").assertDoesNotExist()
            ui.onNodeWithText("取消").performClick()
            visible("现场视频热门")
            ui.onNodeWithText("网易云").performClick()
            visible("原版最新")
            ui.runOnIdle { c.send(PlaybackCommand.Next) }
            await { c.state.value.entryId != state.entryId && c.state.value.isPlaying }
            ui.onNodeWithText("原版最新").assertExists()
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithContentDescription("播放进度").assertExists()
            ui.onNodeWithContentDescription("查看评论").assertIsDisplayed()
            ui.onNodeWithContentDescription("歌曲详情").performClick()
            ui.onNodeWithText("歌曲详情").assertExists()
            ui.onNodeWithText("查看评论").assertDoesNotExist()
            ui.onNodeWithContentDescription("查看评论").assertDoesNotExist()
            assertEquals(state.sessionId,c.state.value.sessionId)
        } finally { ui.runOnIdle { c.send(PlaybackCommand.Pause) } }
    }
}
