package local.tingyu.player.metadata

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import local.tingyu.player.comments.CommentCache
import local.tingyu.player.comments.CommentRepository
import local.tingyu.player.db.*
import local.tingyu.player.history.track
import local.tingyu.player.library.memoryDb
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MatchWorkerTest {
    @Test fun failedTagReadDoesNotPromoteAFileNameToAnEmbeddedTitle() = runBlocking {
        val db = memoryDb()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        try {
            db.library().put(track("a","会议录音").copy(artist = "甲"))
            db.library().put(MediaFileEntity("a","v",1,"content://invalid.test/missing","会议录音.flac",
                null,4,1,1,"FLAC",null,null,null,"{}"))
            db.settings().put(SettingEntity("online","true",true))
            val metadata = MetadataRepository(context,db,AssetCache(context,db))
            metadata.reindex("a")
            val sent = mutableListOf<String>()
            val runner = MatchRunner(db,MetadataProvider { sent += it.title; emptyList() })
            runner.search("a",setOf(Field.Album))
            assertTrue(sent.isEmpty())
            assertEquals("会议录音",db.library().track("a")!!.title)
            ChoiceRepository(db,metadata).choose("a",Field.Title,SourceRef("海风"))
            runner.search("a",setOf(Field.Album))
            assertEquals(listOf("海风"),sent)
        } finally { db.close() }
    }

    @Test fun rawFilenamesStayLocalUntilTheTitleIsKnown() = runBlocking {
        val db = memoryDb()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        try {
            val titles = mutableListOf<String>()
            val runner = MatchRunner(db,MetadataProvider { titles += it.title; emptyList() })
            val lyrics = object : SongSource {
                override suspend fun search(words: String): List<CloudSong> {
                    titles += words
                    return emptyList()
                }
                override suspend fun detail(id: Long): CloudSong? = null
                override suspend fun lyrics(id: String): ByteArray? = null
                override suspend fun cover(song: CloudSong): ByteArray? = null
            }
            val cloud = CloudMatch(db,AssetCache(context,db),lyrics,lyrics)
            val comments = CommentRepository(db,CommentCache(context.cacheDir.resolve("testComments")))
            db.settings().put(SettingEntity("online","true",true))
            db.settings().put(SettingEntity("neteaseAuto","previous-version",true))
            suspend fun checkTitle(name: String,title: String,source: String,allowed: Boolean) {
                val track = track("a",title).copy(artist = "甲")
                db.library().put(track)
                db.library().put(MediaFileEntity("a","v",1,"content://audio/1",name,null,4,1,1,
                    "FLAC",null,null,null,"""{"titleSource":"$source"}"""))
                titles.clear()
                runner.search("a",setOf(Field.Album))
                cloud.fill("a")
                assertEquals(source,if (allowed) listOf(title,"$title 甲") else emptyList(),titles)
                assertEquals(source,if (allowed) "$title 甲" else "",comments.keywords(track))
            }
            checkTitle("录音.flac","录音","文件名",false)
            checkTitle("01. 录音.flac","录音","文件名",false)
            checkTitle("录音.weba","录音.weba","未知",false)
            checkTitle("歌曲.flac","歌曲","内嵌",true)
            checkTitle("歌曲.flac","歌曲","手选",true)
            checkTitle("甲 - 歌曲.flac","歌曲","文件名",true)
        } finally { db.close() }
    }

    @Test fun ambiguousFilenameNeedsExplicitSearchWords() = runBlocking {
        val db = memoryDb()
        try {
            db.library().put(track("a","甲 - 乙"))
            db.library().put(MediaFileEntity("a","v",1,"content://audio/1","甲 - 乙.flac",null,4,1,1,
                "FLAC",null,null,null,"""{"titleSource":"文件名 · 待确认"}"""))
            db.settings().put(SettingEntity("online","true",true))
            val sent = mutableListOf<MatchQuery>()
            val runner = MatchRunner(db,MetadataProvider {
                sent += it
                listOf(Candidate("歌曲","歌手",null,null))
            })
            val fields = setOf(Field.Title)
            runner.search("a",fields)
            runner.search("a",fields,"  ")
            assertTrue(sent.isEmpty())
            assertEquals("歌曲",runner.search("a",fields,"歌曲").single().title)
            assertEquals(listOf(MatchQuery("歌曲",null)),sent)
        } finally { db.close() }
    }

    @Test fun duplicateRequestsShareOneCall() = runBlocking {
        val db = memoryDb()
        try {
            db.library().put(track("a","甲"))
            db.library().put(MediaFileEntity("a","v",1,"content://audio/1","a.flac",null,4,1,1,"FLAC",null,null,null,"{}"))
            db.settings().put(SettingEntity("online","true",true))
            var count = 0
            val runner = MatchRunner(db,MetadataProvider {
                count++
                delay(250)
                listOf(Candidate("甲","乙",null,null))
            })
            val results = List(2) { async { runner.search("a",setOf(Field.Artist)) } }.awaitAll()
            assertEquals(1,count)
            assertTrue(results.all { it.single().artist == "乙" })
        } finally { db.close() }
    }
    @Test fun cancelAndLateReply() = runBlocking {
        val db = memoryDb()
        try {
            db.library().put(track("a","甲"))
            db.library().put(MediaFileEntity("a","v",1,"content://audio/1","secret.flac","secret",4,1,1,"FLAC",null,null,null,"{}"))
            var requests = 0
            var change: suspend () -> Unit = {}
            val runner = MatchRunner(db,MetadataProvider { query ->
                assertEquals(MatchQuery("甲",null),query)
                requests++
                change()
                listOf(Candidate("甲","乙","专辑",200000))
            })
            val fields = setOf(Field.Album)
            runner.search("a",fields)
            assertEquals(0,requests)
            db.settings().put(SettingEntity("online","true",true))
            change = { db.metadata().put(FieldChoiceEntity("a","album","text","手选",true,1)) }
            assertTrue(runner.search("a",fields).isEmpty())
            assertEquals(1,requests)
            change = { db.settings().put(SettingEntity("online","false",true)) }
            assertTrue(runner.search("a",setOf(Field.Artist)).isEmpty())
            db.settings().put(SettingEntity("online","true",true))
            change = {}
            assertEquals(1,runner.search("a",setOf(Field.Artist)).size)
            assertTrue(MatchRunner(db,MetadataProvider { emptyList() }).search("a",setOf(Field.Artist)).isEmpty())
            for (failure in listOf(java.net.SocketTimeoutException(),IOException("429"))) {
                val api = MatchRunner(db,MetadataProvider { throw failure })
                assertTrue(runCatching { api.search("a",setOf(Field.Artist)) }.exceptionOrNull() is IOException)
            }
            assertEquals("手选",db.metadata().choices("a").single().sourceRef)
            val pending = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val delayed = MatchRunner(db,MetadataProvider { q ->
                if (q.title == "旧") { pending.complete(Unit); release.await() }
                listOf(Candidate(q.title,q.title,null,null))
            })
            val slow = async { delayed.search("a",setOf(Field.Artist),"旧") }
            pending.await()
            delayed.search("a",setOf(Field.Artist),"新")
            release.complete(Unit)
            slow.await()
            assertEquals("新",Candidate.decode(db.cache().setting("match.a.1")).single().title)
        } finally { db.close() }
    }
}
