package local.tingyu.player.comments

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import local.tingyu.player.db.*
import local.tingyu.player.history.track
import local.tingyu.player.library.memoryDb
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CommentRepositoryTest {
    @Test fun separateChoicesSurviveClearAndCannotRewriteArtworkOrMixVersions() = runBlocking {
        val db = memoryDb()
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,"testComments")
        try {
            val first = track("studio","示例")
            val second = track("other","示例")
            db.library().put(first)
            db.library().put(second)
            val repo = CommentRepository(db,CommentCache(dir))
            val lyric = FieldChoiceEntity("studio","lyrics","netease","11",true,1)
            val art = FieldChoiceEntity("studio","cover","netease","22",true,1)
            db.metadata().put(lyric)
            assertEquals("11",repo.bound(first,CommentSite.NetEase)?.id)
            db.metadata().put(art)
            assertNull(repo.bound(first,CommentSite.NetEase))
            val saved = CommentTarget(CommentSite.NetEase,"33","单独选择","版本")
            val bv = CommentTarget(CommentSite.Bili,"BV1De411p77r","视频","演出",aid=243082173)
            repo.choose(first.trackId,saved)
            repo.choose(first.trackId,bv)
            repo.cache.clear()
            val reopened = CommentRepository(db,CommentCache(dir))
            assertEquals(saved,reopened.bound(first,CommentSite.NetEase))
            assertEquals(bv,reopened.bound(first,CommentSite.Bili))
            assertNull(reopened.bound(second,CommentSite.Bili))
            assertEquals(setOf(lyric,art),db.metadata().choices("studio").toSet())
            assertTrue(db.backup().settings().none { it.name.startsWith("comment.") })
        } finally { db.close() }
    }
}
