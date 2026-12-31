package local.tingyu.player.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.*
import local.tingyu.player.MainActivity
import local.tingyu.player.comments.*
import local.tingyu.player.ui.player.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CommentViewsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun narrowScreen(content: @Composable () -> Unit) {
        val activity = ui.activity
        ui.runOnIdle {
            activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1.5f,1.6f)) {
                    Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) { content() }
                }
            }
        }
    }

    @Test fun longCommentExpandsAndCollapsesWithoutInventingReplyCounts() {
        val text = "一\n二\n三\n四\n五\n六\n七\n八\n九"
        narrowScreen {
            CommentRow(SongComment("1","听众",text,1700000000000,42,-1))
        }
        ui.onNodeWithText("听众").assertIsDisplayed()
        ui.onNodeWithText("回复",substring = true).assertDoesNotExist()
        val body = ui.onNodeWithText(text)
        val collapsed = body.getUnclippedBoundsInRoot().height
        ui.onNodeWithText("展开全文").performScrollTo().performClick()
        assertTrue(body.getUnclippedBoundsInRoot().height > collapsed)
        ui.onNodeWithText("收起").performScrollTo().performClick()
        assertEquals(collapsed,body.getUnclippedBoundsInRoot().height)
    }

    @Test fun candidateSelectionAndOpeningOriginalVideoAreSeparateActions() {
        val video = CommentTarget(CommentSite.Bili,"BV1De411p77r","视频标题","示例 UP 主 · 04:18")
        var opens = 0
        narrowScreen {
            var selected by remember { mutableStateOf(false) }
            if (selected) CommentSource(video,{ selected = false },{ opens++ })
            else CommentCandidate(video) { selected = true }
        }
        ui.onNodeWithText("视频标题").performClick()
        ui.onNodeWithText("查看原视频").performScrollTo().assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(1,opens) }
        ui.onNodeWithText("更换").performScrollTo().performClick()
        ui.onNodeWithText("查看原视频").assertDoesNotExist()
        ui.onNodeWithText("视频标题").assertHasClickAction()
    }

    @Test fun imagesOnlyUseTrustedCdnPathsWithoutLinkTracking() {
        assertEquals("https://i0.hdslb.com/bfs/archive/test.jpg",
            commentImageUrl("http://i0.hdslb.com/bfs/archive/test.jpg?from=share"))
        assertNull(commentImageUrl("https://i0.hdslb.com.evil.test/a.jpg"))
        assertNull(commentImageUrl("https://untrusted@i0.hdslb.com/bfs/archive/a.jpg"))
        assertNull(commentImageUrl("https://imge.kugou.com:8443/a.jpg"))
        assertNull(commentImageUrl("file:///storage/a.jpg"))
    }
}
