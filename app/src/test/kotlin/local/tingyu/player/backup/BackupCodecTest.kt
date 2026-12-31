package local.tingyu.player.backup

import local.tingyu.player.db.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.CharacterCodingException
import java.util.UUID

class BackupCodecTest {
    private fun id() = UUID.randomUUID().toString()
    private val t = BackupTrack(id(),"甲",null,null,null,1000,"1".repeat(64))
    private val item = PlayEventEntity(id(),t.id,10,510,620,1000,550)
    private val snapshot = BackupV1(id(),700,listOf(t),listOf(FavoriteEntity(t.id,20)),
        listOf(BackupList(id(),"我的",listOf(t.id))),listOf(item),mapOf("lyrics" to "[20,10,true,false]"))

    @Test fun roundTripWhitelist() {
        val text = BackupCodec.encode(snapshot)
        assertEquals(snapshot,BackupCodec.decode(text))
        assertTrue(text.contains("\"formatVersion\":1"))
        for (bad in listOf(text.replace("Version\":1","Version\":2"),text.replace("Version\":1","Version\":\"1\""),
            text.replace("Version\":1","Version\":1,\"formatVersion\":1"),text+"{}", "[".repeat(17)+"0"+"]".repeat(17)))
            assertTrue(runCatching { BackupCodec.decode(bad) }.isFailure)
        for (bad in listOf(snapshot.copy(tracks = emptyList()), snapshot.copy(settings = mapOf("online" to "true")),
            snapshot.copy(events = listOf(item,item)),snapshot.copy(events = List(100001) { item }),
            snapshot.copy(playlists = listOf(BackupList(id(),"甲",listOf(t.id,t.id)))))) {
            assertTrue(runCatching { BackupCodec.encode(bad) }.isFailure)
        }
    }
    @Test fun portablePreferencesExcludeDeviceEffects() {
        val settings = mapOf(
            "audio" to local.tingyu.player.playback.AudioSettings(seconds = 6, normalize = true).encode(),
            "appearance" to local.tingyu.player.ui.theme.Appearance(mode = 2).encode())
        val data = snapshot.copy(settings = settings)
        assertEquals(data,BackupCodec.decode(BackupCodec.encode(data)))
        val bad = local.tingyu.player.playback.AudioSettings(eq = true, bands = listOf(4)).encode()
        for (s in listOf(mapOf("audio" to bad), mapOf("overlay" to "true"), mapOf("appearance" to "{}"))) {
            assertTrue(runCatching { BackupCodec.encode(snapshot.copy(settings = s)) }.isFailure)
        }
    }

    @Test fun rejectOversizedFieldsBeforeTheyCanReachTheDatabase() {
        val json = BackupCodec.encode(snapshot)
        val huge = "甲".repeat(750_000)
        for (label in listOf("甲","我的")) {
            val raw = json.replace(label,huge)
            assertTrue(runCatching { BackupCodec.decode(raw) }.isFailure)
        }
    }

    @Test fun conflictCopyIsStillExportableWithoutSplittingEmoji() {
        val list = snapshot.playlists.single()
        assertEquals("我的（备份）",list.conflictName())
        val original = list.copy(name = "甲".repeat(4091) + "🌙乙丙丁")
        val copy = original.copy(name = original.conflictName())
        val backup = snapshot.copy(playlists = listOf(copy))
        assertEquals(backup,BackupCodec.decode(BackupCodec.encode(backup)))
        assertEquals("甲".repeat(4091) + "（备份）",copy.name)
    }

    @Test fun streamHonorsUtf8AndByteLimitEvenWithTrailingWhitespace() {
        val json = BackupCodec.encode(snapshot).toByteArray()
        val data = ByteArray(32*1024*1024 + 1) { 32 }
        json.copyInto(data)
        assertEquals(snapshot,BackupCodec.decode(data.inputStream(0,data.size-1)))
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(data.inputStream()) }
        json[json.indexOfFirst { it < 0 }] = -1
        assertThrows(CharacterCodingException::class.java) { BackupCodec.decode(json.inputStream()) }
    }

    @Test fun ambiguousDigestStopsAtSecondMatch() {
        val group = object : AbstractList<BackupTrack>() {
            override val size = 100_000
            override fun get(index: Int): BackupTrack {
                check(index < 2) { "已找到两条相同摘要的记录，不应再扫描整个分组" }
                return t.copy(id = id())
            }
        }
        assertNull(TrackMatcher.unique(t,group,listOf(t)))
    }

    @Test fun ambiguousDigest() {
        val a = t.copy(id = id())
        assertNull(TrackMatcher.unique(t,listOf(t,a),listOf(a)))
        assertNull(TrackMatcher.unique(t,listOf(t),listOf(a,t)))
        assertNull(TrackMatcher.unique(t.copy(digest = null),listOf(t),listOf(a)))
        assertEquals(a.id,TrackMatcher.unique(t,listOf(t),listOf(a)))
    }
}
