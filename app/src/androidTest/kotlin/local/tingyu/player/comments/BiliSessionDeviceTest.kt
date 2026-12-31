package local.tingyu.player.comments

import android.webkit.CookieManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BiliSessionDeviceTest {
    @Test fun onlyTheLocalTestSessionIsUsedAndItCanBeRemoved() = runBlocking {
        // 只在隔离的 Debug WebView 写入合成数据，不发出任何网络请求。
        val api = "https://api.bilibili.com/x/v2/reply?type=1&oid=123"
        val store = CookieManager.getInstance()
        assertFalse(BiliSession.saved())
        store.setCookie(api,"SESSDATA=local-test-only; Path=/; Secure; HttpOnly; Max-Age=60")
        try {
            assertTrue(BiliSession.saved())
            assertTrue(BiliSession.forRequest(api)?.contains("local-test-only") == true)
            assertNull(BiliSession.forRequest("https://www.bilibili.com/"))
            assertNull(BiliSession.forRequest("https://api.bilibili.com/x/v2/reply/add"))
            assertNull(BiliSession.forRequest("https://music.163.com/"))
        } finally { BiliSession.clear() }
        assertFalse(BiliSession.saved())
        assertNull(BiliSession.forRequest(api))
    }
}
