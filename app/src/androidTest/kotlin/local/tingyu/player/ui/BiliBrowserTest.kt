package local.tingyu.player.ui

import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.CookieManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import local.tingyu.player.MainActivity
import local.tingyu.player.comments.*
import local.tingyu.player.ui.player.BiliControls
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class BiliBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var selected: String? = null
    private var changed = false

    private fun controls(start: String? = null) {
        val activity = ui.activity
        val cache = activity.model.app.comments.cache
        ui.runOnIdle {
            activity.setContent {
                var page by remember { mutableStateOf(start) }
                BiliControls(cache,page,{ page = it }) { id,refresh ->
                    selected = id
                    changed = refresh
                    page = null
                }
            }
        }
    }

    @Test fun clearingLoginRequiresConfirmationAndResetsOnlyVideoData() {
        val cache = ui.activity.model.app.comments.cache
        val net = CommentTarget(CommentSite.NetEase,"187","示例","")
        val video = CommentTarget(CommentSite.Bili,"BV1De411p77r","示例","")
        val page = CommentPage(CommentSort.Hot,listOf(SongComment("1","示例","测试",1,1,1)))
        runBlocking {
            for (item in listOf(net,video)) cache.put(item,CommentSnapshot(1L,page),cache.epoch)
        }
        CookieManager.getInstance().setCookie("https://api.bilibili.com/",
            "SESSDATA=local-test-only; Path=/; Secure; HttpOnly; Max-Age=60")
        try {
            controls()
            ui.waitUntil(8000) { ui.onAllNodesWithText("清除登录").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("清除登录").performClick()
            ui.onNodeWithText("取消").performClick()
            assertTrue(runBlocking { BiliSession.saved() })
            ui.onNodeWithText("清除登录").performClick()
            ui.onNodeWithText("确认清除").performClick()
            ui.waitUntil(8000) { changed }
            ui.onNodeWithText("登录 B 站").assertIsDisplayed()
            runBlocking {
                assertFalse(BiliSession.saved())
                assertNull(cache.read(video,CommentSort.Hot))
                assertEquals(page,cache.read(net,CommentSort.Hot)?.page)
            }
        } finally { runBlocking { BiliSession.clear() } }
    }

    private fun webText(text: String): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            if (node.isVisibleToUser && node.text?.contains(text) == true) matches.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it) }
        }
        instrumentation.uiAutomation.rootInActiveWindow?.takeIf {
            it.packageName == instrumentation.targetContext.packageName
        }?.let { visit(it) }
        return matches
    }

    @Test fun officialLoginOpensInsideAppAndClosingWithoutLoginDoesNotAuthenticate() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveBiliWeb") == "true")
        controls()
        ui.onNodeWithText("登录 B 站").performClick()
        ui.onNodeWithText("打开登录页").performClick()
        ui.waitUntil(20000) { webText("账号密码登录").isNotEmpty() || webText("手机号登录").isNotEmpty() }
        ui.onNodeWithText("验证登录").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("尚未确认登录",substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("关闭 B 站网页").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("验证登录").fetchSemanticsNodes().isEmpty() }
        assertFalse(changed)
        assertFalse(runBlocking { BiliSession.saved() })
    }

    @Test fun selectingPublicWebSearchResultReturnsOnlyBvToPicker() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveBiliWeb") == "true")
        controls("https://search.bilibili.com/all?keyword=" + java.net.URLEncoder.encode("梦然 少年 MV","UTF-8"))
        fun video(): AccessibilityNodeInfo? {
            for (node in webText("少年")) {
                if (node.isEditable || node.className == "android.webkit.WebView") continue
                var link: AccessibilityNodeInfo? = node
                while (link != null && !link.isClickable && link.className != "android.webkit.WebView") link = link.parent
                if (link != null && link.isClickable && !link.isEditable && link.className != "android.webkit.WebView")
                    return link
            }
            return null
        }
        fun tap(node: AccessibilityNodeInfo) {
            val bounds = android.graphics.Rect()
            node.getBoundsInScreen(bounds)
            assertFalse(bounds.isEmpty)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation
                .executeShellCommand("input tap ${bounds.centerX()} ${bounds.centerY()}")).use { it.readBytes() }
        }
        ui.waitUntil(20000) { video() != null }
        tap(requireNotNull(video()))
        ui.waitUntil(10000) {
            selected != null || webText("打开哔哩哔哩APP").any { it.text.toString() == "打开哔哩哔哩APP" }
        }
        if (selected == null) tap(webText("取消").last { it.text.toString() == "取消" })
        ui.waitUntil(10000) { selected != null }
        assertTrue(selected!!.matches(Regex("BV1[0-9A-Za-z]{9}")))
    }
}
