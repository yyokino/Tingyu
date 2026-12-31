package local.tingyu.player.comments

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommentCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val net = CommentTarget(CommentSite.NetEase, "187", "歌曲", "歌手")
    private val video = CommentTarget(CommentSite.Bili,"BV1De411p77r","示例","UP",aid = 123L)
    private val page = CommentPage(CommentSort.Hot,listOf(SongComment("2","听众","测试",1,2,0)))

    @Test fun offlineSnapshotStaysReadableButEachListExpiresIndependently() = runBlocking {
        val root = temp.newFolder()
        val cache = CommentCache(root)
        val snap = CommentSnapshot(1000L,page)
        cache.put(net,snap,cache.epoch)
        val saved = CommentCache(root).read(net,CommentSort.Hot)
        assertEquals(snap,saved)
        assertNull(cache.read(net.copy(id="188"),CommentSort.Hot))
        assertNull(cache.read(net,CommentSort.Latest))
        assertTrue(saved!!.fresh(86400999L))
        assertFalse(saved.fresh(86401000L))
        assertFalse(saved.fresh(1L))
        for (sort in listOf(CommentSort.Latest,CommentSort.Mixed)) {
            val recent = CommentSnapshot(1000L,page.copy(sort=sort))
            assertTrue(recent.fresh(600999L))
            assertFalse(recent.fresh(601000L))
        }
    }

    @Test fun clearDiscardsLateResponsesAndDamagedCacheCannotBreakPlayback() = runBlocking {
        val root = temp.newFolder()
        val cache = CommentCache(root)
        val initial = cache.epoch
        val snap = CommentSnapshot(42L,page)
        cache.put(net,snap,initial)
        assertTrue(cache.size() > 0)
        root.listFiles()!!.single().writeText("{")
        assertNull(cache.read(net,CommentSort.Hot))
        cache.clear()
        cache.put(net,snap,initial)
        assertEquals(0L,cache.size())
        cache.put(net,snap,cache.epoch)
        assertEquals(snap,cache.read(net,CommentSort.Hot))
    }

    @Test fun confirmedEmptyRefreshInvalidatesOnlyThatList() = runBlocking {
        val root = temp.newFolder()
        val cache = CommentCache(root)
        cache.put(net,CommentSnapshot(1,page),cache.epoch)
        cache.put(net,CommentSnapshot(2,page.copy(sort = CommentSort.Latest)),cache.epoch)
        cache.put(net,CommentSnapshot(3,page.copy(rows = emptyList())),cache.epoch)
        val reopened = CommentCache(root)
        assertNull(reopened.read(net,CommentSort.Hot))
        assertEquals(2L,reopened.read(net,CommentSort.Latest)?.saved)
    }

    @Test fun freshGuestResultsMustRefreshAfterLoginEvenForAnotherSong() {
        val guest = CommentSnapshot(1000,page)
        assertTrue(guest.fresh(2000,false))
        assertFalse(guest.fresh(2000,true))
        assertTrue(guest.copy(withLogin = true).fresh(2000,true))
        assertFalse(guest.copy(withLogin = true).fresh(2000,false))
    }

    @Test fun logoutInvalidatesOnlyVideoCacheAndRejectsLateResponses() = runBlocking {
        val cache = CommentCache(temp.newFolder())
        val old = cache.epoch
        val snap = CommentSnapshot(1000,page)
        cache.put(video,snap,old)
        cache.put(net,snap,old)
        cache.clearVideos()
        cache.put(video,snap,old)
        assertNull(cache.read(video,CommentSort.Hot))
        assertEquals(snap,cache.read(net,CommentSort.Hot))
    }

    @Test fun linksRejectInjectedIdsAndOnlyAcceptOfficialVideoSelections() {
        assertEquals("https://music.163.com/song?id=187",net.url())
        assertEquals("https://www.bilibili.com/video/BV1De411p77r/",video.url())
        assertNull(video.copy(id="BV1De411p77r?gourl=evil").url())
        assertNull(net.copy(id="../1").url())
        assertEquals(video.id,biliVideoSelection("https://m.bilibili.com/video/BV1De411p77r/?from=share"))
        assertNull(biliVideoSelection("https://evil.test/video/BV1De411p77r"))
        assertNull(biliVideoSelection("https://www.bilibili.com/video/BV1De411p77r.invalid"))
    }
}
