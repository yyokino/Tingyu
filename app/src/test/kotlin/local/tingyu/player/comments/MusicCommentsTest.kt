package local.tingyu.player.comments

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MusicCommentsTest {
    private val net = CommentTarget(CommentSite.NetEase, "186016", "测试", "歌手")
    private val kg = CommentTarget(CommentSite.KuGou, "ABCDEF0123456789ABCDEF0123456789", "测试", "歌手")

    @Test fun separateHotAndLatestWithoutPinsOrReplies() = runBlocking {
        val source = MusicComments { url ->
            when (url) {
                "https://music.163.com/api/v1/resource/hotcomments/R_SO_4_186016?limit=50&offset=0" ->
                    """{"code":200,"topComments":[{"commentId":7,"content":"置顶"}],"hotComments":[
                        {"commentId":3,"content":"热评","user":{"nickname":"小雨","avatarUrl":"http://p2.music.126.net/a.jpg"},
                         "likedCount":120,"time":1700000000000},
                        {"commentId":3,"content":"重复"},
                        {"commentId":9,"content":"回复","parentCommentId":3},
                        {"commentId":2,"content":"第二条","likedCount":500}
                    ]}"""
                "https://music.163.com/api/v1/resource/comments/R_SO_4_186016?limit=50&offset=0" ->
                    """{"code":200,"hotComments":[{"commentId":2,"content":"热评"}],"comments":[
                        {"commentId":4,"content":"最新","user":{"avatarUrl":"https://p1.music.126.net@evil.test/a.jpg"}},
                        null,{"commentId":6,"content":null}
                    ]}"""
                else -> error("歌曲或接口错误")
            }
        }
        val hot = source.load(net, CommentSort.Hot)
        assertEquals(CommentSort.Hot,hot.sort)
        assertEquals(listOf("3","2"),hot.rows.map { it.id })
        assertEquals("小雨",hot.rows.first().author)
        assertEquals(1700000000000L,hot.rows.first().timeMs)
        assertEquals(120L,hot.rows.first().likes)
        assertEquals("https://p2.music.126.net/a.jpg",hot.rows.first().avatar)
        val latest = source.load(net, CommentSort.Latest)
        assertEquals(CommentSort.Latest,latest.sort)
        assertEquals("最新",latest.rows.single().text)
        assertNull(latest.rows.single().avatar)
    }

    @Test fun fillsAfterFilteringAndStopsAtFifty() = runBlocking {
        val source = MusicComments { url ->
            val ids = when (url.substringAfter("offset=")) {
                "0" -> (1..49).toList() + 49
                "50" -> listOf(49,50,51)
                else -> error("已满 50 条，不能继续翻页")
            }
            val entries = ids.joinToString(",") { """{"commentId":$it,"content":"文"}""" }
            """{"code":200,"more":true,"comments":[$entries]}"""
        }
        val rows = source.load(net,CommentSort.Latest).rows
        assertEquals(50,rows.size)
        assertEquals("50",rows.last().id)
    }

    @Test fun kuGouMixedDoesNotInventRankings() = runBlocking {
        val source = MusicComments { url ->
            assertTrue(url.startsWith("https://mcomment.kugou.com/index.php?r=commentsv2/getCommentWithLike&"))
            assertTrue(url.contains("extdata=${kg.id}&"))
            val entries = when {
                "&p=1&" in url -> """{"id":"41","pid":"0","content":"甲","user_name":"听众","reply_num":4,
                    "like":{"likenum":11},"addtime":"2024-01-01 08:00:00","user_pic":"http://imge.kugou.com/a.jpg"},
                    {"id":"42","pid":"41","content":"楼中楼"}"""
                "&p=2&" in url -> """{"id":"41","content":"重复"},{"id":"43","content":"乙","like":{"count":99}}"""
                else -> error("已到末页")
            }
            """{"status":1,"err_code":0,"maxPage":2,"list":[$entries]}"""
        }
        val page = source.load(kg,CommentSort.Hot)
        assertEquals(CommentSort.Mixed,page.sort)
        assertEquals(listOf("甲","乙"),page.rows.map { it.text })
        assertEquals(99L,page.rows.last().likes)
        assertEquals(SongComment("41","听众","甲",1704067200000L,11,4,
            "https://imge.kugou.com/a.jpg"),page.rows.first())
    }

    @Test fun failureCannotBeCachedAsEmpty() {
        for (body in listOf("""{"code":403,"comments":[]}""","""{"code":200}""","<html/>")) {
            assertThrows(IOException::class.java) {
                runBlocking { MusicComments { body }.load(net,CommentSort.Latest) }
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking { MusicComments { """{"status":0,"list":[]}""" }.load(kg,CommentSort.Mixed) }
        }
        val source = MusicComments { """{"code":200,"comments":[],"total":0}""" }
        assertTrue(runBlocking { source.load(net,CommentSort.Latest) }.rows.isEmpty())
    }

    @Test fun secondPageFailurePreservesFirstPageButNeverSwallowsCancellation() {
        fun partial(cause: Exception) = MusicComments {
            if ("&p=1&" !in it) throw cause
            """{"status":1,"maxPage":2,"list":[{"id":1,"content":"已加载"}]}"""
        }
        val page = runBlocking { partial(IOException()).load(kg,CommentSort.Mixed) }
        assertEquals("已加载",page.rows.single().text)
        assertNotNull(page.notice)
        assertThrows(CancellationException::class.java) {
            runBlocking { partial(CancellationException()).load(kg,CommentSort.Mixed) }
        }
    }

    @Test fun contradictoryEmptyPagesAreNotEvidenceOfZeroComments() {
        for ((target,json) in listOf(net to """{"code":200,"total":12,"more":true,"comments":[]}""",
            kg to """{"status":1,"err_code":0,"maxPage":3,"list":[]}""")) {
            assertThrows(IOException::class.java) {
                runBlocking { MusicComments { json }.load(target,CommentSort.Latest) }
            }
        }
    }

    @Test fun accessRestrictionsExplainWhyTheListIsMissing() {
        for (source in listOf(MusicComments { throw IOException("HTTP 429") },MusicComments { """{"code":403}""" })) {
            val reason = assertThrows(IOException::class.java) {
                runBlocking { source.load(net,CommentSort.Hot) }
            }
            assertTrue(reason.message.orEmpty().contains("受限"))
        }
    }

    @Test fun repeatedPagesWarnAndDoNotInventEngagement() = runBlocking {
        val page = MusicComments {
            """{"code":200,"comments":[{"commentId":1,"content":"示例"}],"more":true}"""
        }.load(net,CommentSort.Latest)
        assertNotNull(page.notice)
        assertEquals(-1L,page.rows.single().likes)
    }

    @Test fun rejectsMalformedSongIdsBeforeRequest() {
        for (target in listOf(net.copy(id="1&offset=5"),kg.copy(id="bad"))) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { MusicComments { error("不应联网") }.load(target,CommentSort.Hot) }
            }
        }
    }
}
