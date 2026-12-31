package local.tingyu.player.comments

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BiliCommentsTest {
    private val video = CommentTarget(CommentSite.Bili,"BV1De411p77r","示例","UP",aid = 123L)
    private val detail = """{"code":0,"data":{"bvid":"BV1De411p77r","aid":123,"title":"示例","owner":{"name":"UP"},"duration":242}}"""

    @Test fun ignoresOversizedVideoLabelsAndStillOffersValidChoices() = runBlocking {
        val oversized = "长".repeat(8192)
        val rows = listOf(
            """{"aid":124,"bvid":"BV1De411p77s","title":"$oversized"}""",
            """{"aid":125,"bvid":"BV1De411p77t","title":"示例","author":"$oversized"}""",
            """{"aid":126,"bvid":"BV1De411p77u","title":"示例","duration":"$oversized"}""",
        )
        val valid = """{"aid":123,"bvid":"BV1De411p77r","title":"示例","author":"UP"}"""
        val source = BiliComments(request = {
            """{"code":0,"data":{"result":[${(rows + valid).joinToString()}]}}"""
        })
        assertEquals(listOf(video.id),source.search("示例").map { it.id })
    }

    @Test fun searchesByKeywordAndRemovesMarkupAndDuplicateVideos() = runBlocking {
        val row = """{"aid":123,"bvid":"BV1De411p77r","title":"<em class='keyword'>少年</em> MV","author":"UP","duration":"4:02","pic":"//i0.hdslb.com/bfs/archive/abc.jpg"}"""
        val source = BiliComments(request = {
            assertTrue(it.startsWith("https://api.bilibili.com/x/web-interface/search/type?"))
            assertTrue(it.contains("keyword=%E5%B0%91%E5%B9%B4%20MV"))
            """{"code":0,"data":{"result":[$row,$row,{"bvid":"非法"}]}}"""
        })
        val found = source.search("少年 MV").single()
        assertEquals("少年 MV",found.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/abc.jpg",found.cover)
        assertTrue("UP" in found.subtitle && "4:02" in found.subtitle)
    }

    @Test fun resolvesBvAndShareWithoutSendingTrackingParameters() = runBlocking {
        val source = BiliComments(request = {
            assertEquals("https://api.bilibili.com/x/web-interface/view?bvid=BV1De411p77r",it)
            detail
        }, redirect = {
            assertEquals("https://b23.tv/aB01cd",it)
            "https://www.bilibili.com/video/BV1De411p77r/?share=private"
        })
        for (text in listOf("BV1De411p77r","分享 https://m.bilibili.com/video/BV1De411p77r?p=2",
            "【歌曲】哔哩哔哩 https://b23.tv/aB01cd?share=private")) {
            val target = source.search(text).single()
            assertEquals(video.id,target.id)
            assertEquals(video.aid,target.aid)
            assertTrue("4:02" in target.subtitle)
        }
    }

    @Test fun rejectsImpersonatedHostsAndShortLinksPointingElsewhere() = runBlocking {
        val source = BiliComments(request = { error("不得联网") },redirect = { "https://evil.test/video/BV1De411p77r" })
        for (input in listOf("https://b23.tv/abc", "https://b23.tv.evil.test/xyz",
            "https://www.bilibili.com@evil.test/video/BV1De411p77r", "https://evil.test/?url=https://www.bilibili.com/video/BV1De411p77r",
            "C:\\Music\\demo.flac", "https://www.bilibili.com/video/BV1De411p77r.fake")) {
            assertTrue(runCatching { source.search(input) }.exceptionOrNull() is IOException)
        }
    }

    private fun row(id: Int, root: Int = 0, oid: Int = 123) =
        """{"rpid":$id,"root":$root,"oid":$oid,"content":{"message":"第一行"},"member":{"uname":"甲","avatar":"https://evil.test/t.jpg"},"ctime":1700000000,"like":5,"rcount":3}"""

    private fun page(number: Int,rows: List<String>,size: Int = 20) =
        """{"code":0,"data":{"page":{"num":$number,"size":$size,"count":4607},"replies":[${rows.joinToString()}]}}"""

    @Test fun limitedRankPreservesOnlyUniqueVisibleRootRepliesAndWarns() = runBlocking {
        val results = BiliComments(request = {
            assertTrue(it.contains("type=1&oid=123") && it.contains("sort=1") && it.contains("pn=1"))
            page(1,listOf(row(4),row(8,root=2),row(4),row(6,oid=91)))
        }).load(video,CommentSort.Hot)
        assertEquals(SongComment("4","甲","第一行",1700000000000L,5L,3),results.rows.single())
        assertNotNull(results.notice)
    }

    @Test fun missingStatisticsMustStayUnknown() = runBlocking {
        val row = """{"oid":123,"rpid":1,"root":0,"content":{"message":"示例"}}"""
        val comment = BiliComments(request = { page(1,listOf(row)) })
            .load(video,CommentSort.Hot).rows.single()
        assertEquals(-1,comment.replies)
        assertEquals(-1L,comment.likes)
    }

    @Test fun paginatesTimeOrderToFiftyUniqueReplies() = runBlocking {
        val result = BiliComments(request = { url ->
            assertTrue(url.contains("sort=0"))
            val n = url.substringAfter("pn=").substringBefore('&').toInt()
            assertTrue(n in 1..3)
            val start = 1 + 19 * (n - 1)
            page(n,(start until start + 20).map { row(it) })
        }).load(video,CommentSort.Latest)
        assertEquals((1..50).map(Int::toString),result.rows.map { it.id })
        assertNull(result.notice)
    }

    @Test fun doesNotMistakeRestrictionForNoComments() = runBlocking {
        for (json in listOf("""{"code":-352}""",page(1,emptyList(),0),"""{"code":0,"data":{"replies":null}}""")) {
            val source = BiliComments(request = { json })
            assertTrue(runCatching { source.load(video,CommentSort.Latest) }.exceptionOrNull() is IOException)
        }
    }

    @Test fun accessErrorsDistinguishLoginFromSearchLimitsAndNeverForceLeaving() = runBlocking {
        val expired = BiliComments(request = { """{"code":-101}""" })
        val limited = BiliComments(request = { """{"code":-352}""" })
        val signIn = runCatching { expired.search("示例") }.exceptionOrNull()
        val retry = runCatching { limited.search("示例") }.exceptionOrNull()
        assertTrue(signIn is BiliAccessException && "登录" in signIn.message.orEmpty())
        assertTrue(retry is BiliAccessException && "受限" in retry.message.orEmpty())
        val partial = BiliComments(request = { page(1,listOf(row(1))) }).load(video,CommentSort.Hot)
        assertFalse(partial.notice.orEmpty().contains("前往"))
    }

    @Test fun preservesFirstPageWhenLaterPageFails() = runBlocking {
        val source = BiliComments(request = {
            if ("pn=1" !in it) throw IOException("untrusted request detail")
            page(1,(1..20).map { id -> row(id) })
        })
        val partial = source.load(video,CommentSort.Latest)
        assertEquals(20,partial.rows.size)
        assertNotNull(partial.notice)
        assertFalse(partial.notice.orEmpty().contains("untrusted"))
    }

    @Test fun rejectsMismatchedVideoAndRecognizesClosedDiscussion() = runBlocking {
        val source = BiliComments(request = { if ("view?" in it) detail else """{"code":12002}""" })
        assertTrue(runCatching { source.search("BV1AB411p77r") }.exceptionOrNull() is IOException)
        val error = runCatching { source.load(video,CommentSort.Hot) }.exceptionOrNull()
        assertTrue(error is IOException && "关闭" in error.message.orEmpty())
    }

    @Test fun keepsOnlyValidUnverifiedBvOnRestrictionButNeverOnMissingVideo() = runBlocking {
        val restricted = BiliComments(request = { throw IOException("HTTP 412") })
        val unresolved = restricted.search(video.id).single()
        assertNull(unresolved.aid)
        assertEquals(video.id,unresolved.id)
        assertTrue("暂不可用" in unresolved.subtitle)
        val available = BiliComments(request = { if ("view?" in it) detail else page(1,listOf(row(1))) })
        assertEquals("1",available.load(unresolved,CommentSort.Hot).rows.single().id)
        val missing = BiliComments(request = { """{"code":-404}""" })
        assertTrue(runCatching { missing.search(video.id) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { restricted.search("BV123") }.exceptionOrNull() is IOException)
    }
}
