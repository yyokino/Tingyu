package local.tingyu.player.comments

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class BiliCommentsLiveTest {
    @Test fun anonymousVideoAndCommentAvailability() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveBiliComments") == "true")
        val source = BiliComments()
        val video = source.search("BV1De411p77r").single()
        if (video.aid == null) {
            assertEquals("BV1De411p77r",video.id)
            Log.i("BiliComments","视频资料访问受限，只保留 BV")
            return@runBlocking
        }
        assertEquals(243082173L,video.aid)
        try {
            val matches = source.search("梦然 少年 MV")
            Log.i("BiliComments","搜索候选 ${matches.size} 条")
            assertTrue(matches.isNotEmpty())
        } catch (_: BiliAccessException) {
            Log.i("BiliComments","搜索访问受限")
        }
        for (sort in listOf(CommentSort.Hot,CommentSort.Latest)) {
            val page = try { source.load(video,sort) } catch (_: BiliAccessException) {
                Log.i("BiliComments","${sort.label} 匿名访问受限")
                continue
            }
            val rows = page.rows
            Log.i("BiliComments","${sort.label} ${rows.size} 条，受限提示 ${page.notice != null}")
            assertTrue(rows.size in 1..50)
            assertEquals(rows.size,rows.distinctBy { it.id }.size)
            assertTrue(rows.all { it.text.isNotBlank() })
            if (rows.size < 50) assertNotNull(page.notice)
        }
    }
}
