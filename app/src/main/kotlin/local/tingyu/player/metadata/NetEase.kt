package local.tingyu.player.metadata

import local.tingyu.player.lyrics.LyricsImport
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

interface CloudSource {
    suspend fun search(words: String): List<CloudSong>
    suspend fun lyrics(id: String): ByteArray?
    suspend fun cover(song: CloudSong): ByteArray?
}

interface SongSource : CloudSource {
    suspend fun detail(id: Long): CloudSong?
}

// 只取歌曲资料、文字歌词和专辑图片。网页接口不接受用户凭据，不追随重定向。
object NetEase : SongSource {
    private const val SITE = "https://music.163.com"
    private val http = CloudHttp("$SITE/")

    private suspend fun json(path: String): JSONObject {
        val response = JSONObject(http.read("$SITE/api/$path").decodeToString())
        if (response.optInt("code") != 200) throw IOException("匹配服务暂不可用")
        return response
    }

    private fun parse(rows: JSONArray?): List<CloudSong> = buildList {
        if (rows == null) return@buildList
        for (i in 0 until minOf(12,rows.length())) {
            val item = rows.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val name = item.optString("name")
            if (id <= 0 || name.isBlank()) continue
            val artists = item.optJSONArray("artists") ?: continue
            val artist = (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }
                .joinToString(" / ")
            val album = item.optJSONObject("album")
            add(CloudSong(id.toString(),name,artist,album?.optString("name").orEmpty(),
                item.optLong("duration").takeIf { it > 0 },album?.optString("picUrl")))
        }
    }

    override suspend fun search(words: String): List<CloudSong> {
        val query = URLEncoder.encode(words,"UTF-8").replace("+","%20")
        return parse(json("search/get/web?s=$query&type=1&limit=12&offset=0")
            .optJSONObject("result")?.optJSONArray("songs")).distinctBy { it.id }
    }

    override suspend fun detail(id: Long) = parse(json("song/detail/?ids=%5B$id%5D&id=$id")
        .optJSONArray("songs")).firstOrNull { it.id == id.toString() }

    override suspend fun lyrics(id: String): ByteArray? {
        val result = json("song/lyric?id=$id&lv=-1&tv=-1")
        if (result.optBoolean("nolyric") || result.optBoolean("uncollected")) return null
        val text = result.optJSONObject("lrc")?.optString("lyric") ?: return null
        val original = LyricsImport.preview(text) ?: return null
        val translation = result.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        if (!original.timed || translation.isBlank()) return text.toByteArray()
        // 只合并与原文同一时间的译文，避免错位译文打断原文的时间轴。
        val times = original.lines.mapTo(hashSetOf()) { it.ms }
        val extra = LyricsImport.preview(translation)?.lines.orEmpty().filter { it.ms in times }
        return buildString {
            append(text)
            for (line in extra) {
                val ms = line.ms ?: continue
                append("\n["); append(ms / 60000); append(':')
                append((ms / 1000 % 60).toString().padStart(2,'0')); append('.')
                append((ms % 1000).toString().padStart(3,'0')); append(']'); append(line.text)
            }
        }.toByteArray()
    }

    override suspend fun cover(song: CloudSong): ByteArray? {
        val url = coverEndpoint(song.picture) ?: coverEndpoint(detail(song.id.toLong())?.picture) ?: return null
        return http.cover(url)
    }
}
