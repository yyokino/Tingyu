package local.tingyu.player.metadata

import org.junit.Assert.*
import org.junit.Test

class CloudSongTest {
    private val track = SongIdentity("What a Wonderful World (Live)", "陈奕迅", 164307)
    private val live = CloudSong("65193", "What a Wonderful World (2007 Live)", "陈奕迅",
        "Eason Moving On Stage 1 (Live)",164306)

    @Test fun preciseOrManual() {
        val studio = live.copy(id = "1",title = "What A Wonderful World",album = "原版")
        val wrongSinger = live.copy(id = "2",artist = "其他歌手")
        val wrongLength = live.copy(id = "3",duration = 219776)
        assertEquals("What a Wonderful World 陈奕迅", track.keywords())
        assertEquals(live,track.automatic(listOf(studio,wrongLength,wrongSinger,live)))
        assertNull(track.automatic(listOf(studio,wrongLength,wrongSinger)))
        assertNull(track.automatic(listOf(live,live.copy(id = "4"))))
        assertNull(track.copy(artist = null).automatic(listOf(live)))
        assertNull(track.copy(duration = null).automatic(listOf(live)))
        assertNull(track.copy(title = "What a Wonderful World (2010 Live)").automatic(listOf(live)))
        assertNull(track.copy(title = "What a Wonderful World").automatic(listOf(live)))
    }

    @Test fun kuGouOnlyAcceptsAlbumImages() {
        val path = "imge.kugou.com/stdmusic/{size}/20250407/20250407171310989593.jpg"
        val expected = "https://imge.kugou.com/stdmusic/800/20250407/20250407171310989593.jpg"
        assertEquals(expected,kuGouCoverEndpoint("http://$path"))
        assertEquals(expected,kuGouCoverEndpoint(expected))
        assertNull(kuGouCoverEndpoint("https://imge.kugou.com@evil.test/stdmusic/800/20250407/123.jpg"))
        assertNull(kuGouCoverEndpoint("https://singerimg.kugou.com/uploadpic/softhead/{size}/20250407/123.jpg"))
        assertNull(kuGouCoverEndpoint("https://$path?redirect=1"))
        assertNull(kuGouCoverEndpoint(null))
    }

    @Test fun onlyAcceptSongIdsAndKnownImageHosts() {
        assertEquals(65193L,cloudSongId("https://music.163.com/#/song?id=65193"))
        assertEquals(65193L,cloudSongId("分享 https://y.music.163.com/m/song?id=65193&userid=9"))
        assertEquals(65193L,cloudSongId("65193"))
        assertNull(cloudSongId("https://example.org/song?id=65193"))
        assertNull(cloudSongId("https://music.163.com/album?id=65193"))
        assertNull(cloudSongId("0"))
        assertEquals("https://p1.music.126.net/abc==/123.jpg?param=640y640",
            coverEndpoint("http://p1.music.126.net/abc==/123.jpg"))
        assertNull(coverEndpoint("https://p1.music.126.net.example.org/a.jpg"))
        assertNull(coverEndpoint("https://p1.music.126.net@evil.test/a.jpg"))
        assertNull(coverEndpoint("https://p1.music.126.net/a.mp3"))
    }
}
