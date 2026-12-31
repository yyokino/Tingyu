package local.tingyu.player.ui

import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.await
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReleaseFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun offlineReleaseFlow() {
        val app = ui.activity
        assertEquals(0,app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        grant(app)
        val c = app.model.connection
        assertFalse(c.state.value.wantsPlay)
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("跨曲交叠").performScrollTo().performClick()
        ui.onNodeWithText("交叠 6 秒").assertExists()
        ui.onNodeWithText("锁屏歌词").performScrollTo().assertIsOn().performClick()
        ui.onNodeWithText("锁屏歌词").assertIsOff()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("随机听歌").performClick()
        await { c.state.value.isPlaying }
        ui.onNodeWithContentDescription("暂停").performClick()
        await { !c.state.value.wantsPlay }
        ui.activityRule.scenario.recreate()
        val second = ui.activity.model.connection
        await { second.state.value.connected }
        assertFalse(second.state.value.wantsPlay)
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("交叠 6 秒").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("锁屏歌词").performScrollTo().assertIsOff()
    }
}
