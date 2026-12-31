package local.tingyu.player.metadata

import local.tingyu.player.lyrics.LyricsImport
import kotlin.math.abs

enum class CloudChannel(val key: String, val label: String) {
    NetEase("netease","网易云"), KuGou("kugou","酷狗")
}

data class CloudSong(
    val id: String, val title: String, val artist: String, val album: String,
    val duration: Long?, val picture: String? = null,
    val channel: CloudChannel = CloudChannel.NetEase,
)

fun cloudSongId(input: String): Long? {
    val value = input.trim()
    return (LyricsImport.songId(value) ?: value).takeIf {
        it.length in 1..18 && it.first() != '0' && it.all { c -> c in '0'..'9' }
    }?.toLongOrNull()
}

private val imageUrl = Regex("""https?://(p\d+\.music\.126\.net/[\w=-]+/\d+\.(?:jpg|jpeg|png|webp))""")
internal fun coverEndpoint(url: String?) = url?.let { imageUrl.matchEntire(it)?.groupValues?.get(1) }
    ?.let { "https://$it?param=640y640" }

private val kuGouImage = Regex("""https?://imge\.kugou\.com/stdmusic/(?:\{size\}|\d{1,4})/(\d{8}/[\w-]+\.(?:jpg|jpeg|png|webp))""")
internal fun kuGouCoverEndpoint(url: String?) = url?.let { kuGouImage.matchEntire(it)?.groupValues?.get(1) }
    ?.let { "https://imge.kugou.com/stdmusic/800/$it" }

private val liveTag = Regex("""(?i)[(（\[]\s*(?:(?:19|20)\d{2}\s*)?(?:live|现场版?|演唱会版?)\s*[)）\]]""")
private val year = Regex("""(?:19|20)\d{2}""")
private val spaces = Regex("""\s+""")
private fun String.normalized() = lowercase().replace(spaces,"").replace('’','\'')

data class SongIdentity(val title: String, val artist: String?, val duration: Long?) {
    private val base = liveTag.replace(title,"").trim()
    private val live = liveTag.find(title)
    private val concertYear = live?.let { year.find(it.value)?.value }

    fun keywords() = listOfNotNull(base,artist).joinToString(" ")

    fun exact(song: CloudSong): Boolean {
        if (artist.isNullOrBlank() || duration == null || duration <= 0 || song.duration == null ||
            abs(duration - song.duration) > 2500 || artist.normalized() != song.artist.normalized()) return false
        val otherLive = liveTag.find(song.title)
        if ((live != null) != (otherLive != null)) return false
        if (concertYear != null && otherLive?.value?.contains(concertYear) != true) return false
        if (live == null && liveTag.containsMatchIn(song.album)) return false
        return base.normalized() == liveTag.replace(song.title,"").normalized()
    }

    // 多个版本都满足条件时交给用户核对，不能只取搜索第一条。
    fun automatic(songs: List<CloudSong>) = songs.distinctBy { it.channel to it.id }.singleOrNull(::exact)
}
