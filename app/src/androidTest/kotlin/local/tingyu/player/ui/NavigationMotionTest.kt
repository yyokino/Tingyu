package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.await
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NavigationMotionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun librarySlidesInAndBackOut() {
        val title = ui.onNodeWithText("本地音乐")
        ui.onNodeWithText("我的音乐").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("全部音乐").performClick()
        ui.mainClock.advanceTimeBy(80)
        val entering = title.fetchSemanticsNode().positionInRoot.x
        ui.mainClock.advanceTimeBy(500)
        val settled = title.fetchSemanticsNode().positionInRoot.x
        assertTrue("进入曲库时应从右侧滑入", entering > settled + 8)
        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(96)
        assertTrue("返回时曲库应向右滑出", title.fetchSemanticsNode().positionInRoot.x > settled + 8)
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("我的音乐").assertIsDisplayed()
        title.assertDoesNotExist()
    }

    @Test fun playerEntersFromBottomAndCollapses() {
        val app = ui.activity
        grant(app)
        ui.onNodeWithText("随机听歌").performClick()
        await { app.model.connection.state.value.isPlaying }
        val session = app.model.connection.state.value.sessionId
        val title = ui.onNodeWithText("正在播放")
        ui.onNodeWithContentDescription("打开播放页").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.mainClock.advanceTimeBy(96)
        val entering = title.fetchSemanticsNode().positionInRoot.y
        ui.mainClock.advanceTimeBy(500)
        val settled = title.fetchSemanticsNode().positionInRoot.y
        assertTrue(entering > settled + 8)
        ui.onNodeWithContentDescription("收起").performClick()
        ui.mainClock.advanceTimeBy(112)
        assertTrue(title.fetchSemanticsNode().positionInRoot.y > settled + 8)
        ui.mainClock.autoAdvance = true
        ui.onNodeWithContentDescription("打开播放页").assertIsDisplayed()
        assertTrue(app.model.connection.state.value.sessionId == session)
    }
}
