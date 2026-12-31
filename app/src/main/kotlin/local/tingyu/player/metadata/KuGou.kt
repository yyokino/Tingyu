package local.tingyu.player.metadata

import android.util.Base64
import local.tingyu.player.lyrics.LyricsImport
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

private val kuGouHttp = CloudHttp()
private val songHash = Regex("[a-fA-F0-9]{32}")

// 只保存搜索结果中的歌曲 hash。歌词凭据每次重新获取，不写入数据库。
internal class KuGou(
    private val request: suspend (String) -> String = { kuGouHttp.read(it).decodeToString() },
) : CloudSource {
    private suspend fun json(url: String, status: Int): JSONObject {
        val raw = request(url).trim().removeSurrounding("<!--KG_TAG_RES_START-->","<!--KG_TAG_RES_END-->")
        val response = JSONObject(raw)
        if (response.optInt("status") != status) throw IOException("歌词服务暂不可用")
        return response
    }

    override suspend fun search(words: String): List<CloudSong> {
        val query = URLEncoder.encode(words,"UTF-8").replace("+","%20")
        val response = json("https://mobileservice.kugou.com/api/v3/lyric/search?version=9108&highlight=1" +
            "&keyword=$query&plat=0&pagesize=20&area_code=1&page=1&with_res_tag=1",1)
        val rows = response.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return buildList {
            for (i in 0 until minOf(20,rows.length())) {
                val row = rows.optJSONObject(i) ?: continue
                val hash = row.optString("hash").uppercase()
                if (!songHash.matches(hash)) continue
                val name = row.optString("filename").trim()
                val artist = row.optString("singername").trim().ifBlank { name.substringBefore(" - ","") }
                val title = name.substringAfter(" - ").trim()
                if (title.isBlank() || artist.isBlank()) continue
                val duration = row.optLong("duration").takeIf { it in 1..86400 }?.times(1000)
                val cover = kuGouCoverEndpoint(row.optJSONObject("trans_param")?.optString("union_cover"))
                add(CloudSong(hash,title,artist,row.optString("album_name"),duration,cover,CloudChannel.KuGou))
            }
        }.distinctBy { it.id }
    }

    override suspend fun cover(song: CloudSong): ByteArray? {
        val url = kuGouCoverEndpoint(song.picture) ?: return null
        return kuGouHttp.cover(url)
    }

    override suspend fun lyrics(id: String): ByteArray? {
        require(songHash.matches(id))
        val rows = json("https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=" +
            "&duration=&hash=$id&album_audio_id=",200).optJSONArray("candidates") ?: return null
        var attempts = 0
        for (i in 0 until minOf(30,rows.length())) {
            val row = rows.optJSONObject(i) ?: continue
            val lyricId = row.optLong("id").takeIf { it > 0 } ?: continue
            val key = row.optString("accesskey")
            if (key.isBlank() || key.length > 128 || row.isNull("accesskey")) continue
            if (++attempts > 3) break
            val encoded = URLEncoder.encode(key,"UTF-8")
            val result = JSONObject(request("https://lyrics.kugou.com/download?ver=1&client=pc&id=$lyricId" +
                "&accesskey=$encoded&fmt=lrc&charset=utf8"))
            // 同一录音有多份歌词，跳过已失效、格式错误和无时间轴的候选。
            if (result.optInt("status") != 200 || result.optString("fmt") != "lrc") continue
            val bytes = try { Base64.decode(result.optString("content"),Base64.DEFAULT) }
                catch (_: IllegalArgumentException) { continue }
            if (LyricsImport.preview(bytes.decodeToString())?.timed == true) return bytes
        }
        return null
    }
}
