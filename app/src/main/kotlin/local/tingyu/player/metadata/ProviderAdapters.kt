package local.tingyu.player.metadata

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.io.IOException

// 仅查询公开的录音基本字段，不下载音频、封面或歌词。
object MusicBrainz : MetadataProvider {
    private val mutex = Mutex()
    private var next = 0L
    override suspend fun search(query: MatchQuery) = searchIfCurrent(query) { true }
    override suspend fun searchIfCurrent(query: MatchQuery,current: suspend () -> Boolean): List<Candidate> = withContext(Dispatchers.IO) {
        mutex.withLock {
            delay((next-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
            ensureActive()
            if (!current()) return@withLock emptyList()
            next = android.os.SystemClock.elapsedRealtime()+1100
            fun quote(s: String) = "\"" + s.replace("\"","") + "\""
            val term = "recording:" + quote(query.title) + (query.artist?.let { " AND artist:" + quote(it) } ?: "")
            val uri = "https://musicbrainz.org/ws/2/recording/?fmt=json&limit=8&query=" + URLEncoder.encode(term,"UTF-8")
            val conn = URL(uri).openConnection() as javax.net.ssl.HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent",TINGYU_USER_AGENT)
                if (conn.responseCode == 429 || conn.responseCode >= 500) throw IOException("服务暂不可用")
                if (conn.responseCode != 200) return@withLock emptyList()
                val raw = conn.inputStream.bufferedReader().use { reader ->
                    val buf = CharArray(4096)
                    buildString {
                        while (true) {
                            ensureActive()
                            val n = reader.read(buf)
                            if (n < 0) break
                            require(length+n < 1048576)
                            append(buf,0,n)
                        }
                    }
                }
                val rows = JSONObject(raw).getJSONArray("recordings")
                List(minOf(8,rows.length())) { i ->
                    val r = rows.getJSONObject(i)
                    Candidate(r.getString("title"),r.optJSONArray("artist-credit")?.optJSONObject(0)?.optString("name"),
                        r.optJSONArray("releases")?.optJSONObject(0)?.optString("title"),r.optLong("length").takeIf { it > 0 })
                }
            } finally { conn.disconnect() }
        }
    }
}
