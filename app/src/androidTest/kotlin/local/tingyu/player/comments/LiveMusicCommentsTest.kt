package local.tingyu.player.comments

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LiveMusicCommentsTest {
    private val source = MusicComments()

    @Test fun netEaseBothLists() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveMusicComments") == "true")
        val net = CommentTarget(CommentSite.NetEase, "186016", "公开测试曲目", "")
        for (sort in listOf(CommentSort.Hot,CommentSort.Latest)) {
            val result = source.load(net,sort)
            assertEquals(sort,result.sort)
            assertEquals(50,result.rows.distinctBy { it.id }.size)
            assertTrue(result.rows.all { it.text.isNotBlank() && it.timeMs > 0 })
            if (sort == CommentSort.Latest) assertTrue(result.rows.zipWithNext().all { (a,b) -> a.timeMs >= b.timeMs })
        }
    }

    @Test fun kuGouMixedList() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveMusicComments") == "true")
        val kg = CommentTarget(CommentSite.KuGou, "8909E1809908CD8E3BF6CF85D98B93F0", "公开测试曲目", "")
        val result = source.load(kg,CommentSort.Mixed)
        assertEquals(CommentSort.Mixed,result.sort)
        assertEquals(50,result.rows.distinctBy { it.id }.size)
        assertTrue(result.rows.all { it.text.isNotBlank() && it.timeMs > 0 })
    }
}
