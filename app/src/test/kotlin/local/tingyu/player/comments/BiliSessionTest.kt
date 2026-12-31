package local.tingyu.player.comments

import org.junit.Assert.*
import org.junit.Test

class BiliSessionTest {
    @Test fun onlySameSiteReadEndpointsCanUseTheAppSession() {
        val api = "https://api.bilibili.com"
        for (path in listOf("/x/web-interface/nav","/x/web-interface/search/type?keyword=abc",
            "/x/web-interface/view?bvid=BV1De411p77r","/x/v2/reply?type=1&oid=123")) {
            assertTrue(biliSessionUrl(api + path))
        }
        for (url in listOf("http://api.bilibili.com/x/v2/reply","$api.evil.test/x/v2/reply",
            "$api@evil.test/x/v2/reply","$api:8080/x/v2/reply","$api/x/v2/reply/add",
            "$api/x/v2/reply/../add","https://b23.tv/abc","https://i0.hdslb.com/bfs/img.jpg",
            "https://music.163.com/x/v2/reply","https://passport.bilibili.com/login")) {
            assertFalse(biliSessionUrl(url))
        }
    }

    @Test fun webNavigationDoesNotOpenOtherAppsOrImpersonators() {
        assertTrue(biliPageAllowed("https://passport.bilibili.com/h5-app/passport/login"))
        assertTrue(biliPageAllowed("https://search.bilibili.com/all?keyword=demo"))
        for (url in listOf("https://passport.bilibili.com@evil.test/","https://passport.bilibili.com.evil.test",
            "javascript:alert(1)","file:///data/a","intent://login","bilibili://login","https://evil.test/",
            "http://www.bilibili.com","https://www.bilibili.com:8080/")) {
            assertFalse(biliPageAllowed(url))
        }
    }

    @Test fun onlyConfirmedLoginIsReportedAsSuccessful() {
        assertTrue(biliLoginConfirmed("""{"code":0,"data":{"isLogin":true}}"""))
        for (body in listOf("""{"code":-101,"data":{"isLogin":true}}""","""{"code":0,"data":{"isLogin":false}}""",
            """{"code":0,"data":{}}""","<html>","{}")) assertFalse(biliLoginConfirmed(body))
    }
}
