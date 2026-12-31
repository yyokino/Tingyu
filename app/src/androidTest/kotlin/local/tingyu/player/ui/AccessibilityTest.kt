package local.tingyu.player.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.await
import org.junit.*

class AccessibilityTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun largeTextLandscape() {
        val activity = ui.activity
        grant(activity)
        val model = activity.model
        ui.runOnIdle {
            activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,1.65f)) {
                    Box(Modifier.requiredSize(680.dp,320.dp)) { AppNavigation(model) }
                }
            }
        }
        ui.onNodeWithContentDescription("设置").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        ui.onNodeWithText("随机听歌").performScrollTo().performClick()
        await { model.connection.state.value.isPlaying }
        val entry = model.connection.state.value.entryId
        ui.onNodeWithContentDescription("设置").performScrollTo().performClick()
        ui.onNodeWithText("深色").performScrollTo().performClick()
        await { runBlocking { model.app.database.settings().observe("appearance").first()?.customized == true } }
        ui.onNodeWithText("选择备份并预览").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("音乐扫描").performScrollTo().assertIsDisplayed()
        Assert.assertEquals(entry,model.connection.state.value.entryId)
        Assert.assertTrue(model.connection.state.value.isPlaying)
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("查看评论").performScrollTo().assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        ui.onNodeWithText("定时").performScrollTo().performClick()
        ui.onNodeWithText("本曲结束后停止").performScrollTo().performClick()
        await { model.connection.state.value.stopAtEnd }
        ui.onNodeWithContentDescription("暂停").performScrollTo().performClick()
    }
}
