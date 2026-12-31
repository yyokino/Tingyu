package local.tingyu.player.metadata

import androidx.room.withTransaction
import local.tingyu.player.db.*
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

data class MatchQuery(val title: String, val artist: String?) {
    companion object {
        private val blocked = Regex(
            """(?i)[/\\:]|[\p{Cntrl}]|\.(?:flac|mp3|wav|m4a|ape|ogg|opus|aac|wma|amr|aiff|alac)(?=\s|$)|[0-9a-f]{32,}"""
        )

        fun safe(title: String, artist: String?): MatchQuery? {
            if (listOfNotNull(title,artist).any { it.length > 180 || it.isBlank() || blocked.containsMatchIn(it) }) return null
            return MatchQuery(title,artist)
        }
    }
}

// 没有可靠标题时不能把整个文件名当作查询词。手选、标签和已拆分出的歌名仍可使用。
internal fun MediaFileEntity.canQueryTitle(title: String): Boolean {
    val origin = source(Field.Title)
    return when {
        origin.contains("待确认") -> false
        origin == "文件名" -> FilenameParser.parse(displayName).any { it.artist != null && it.title == title }
        origin == "未知" -> !title.equals(displayName,true) && !title.equals(displayName.substringBeforeLast('.'),true)
        else -> true
    }
}

data class Candidate(val title: String,val artist: String?,val album: String?,val duration: Long?) {
    fun value(field: Field) = when (field) {
        Field.Title -> title
        Field.Artist -> artist
        Field.Album -> album
        else -> null
    }
    fun json() = JSONObject().put("title",title).put("artist",artist).put("album",album).put("duration",duration)
    companion object {
        fun decode(raw: String?): List<Candidate> {
            val list = JSONArray(raw ?: "[]")
            return List(list.length()) { i ->
                val row = list.getJSONObject(i)
                Candidate(row.getString("title"),row.optString("artist").ifBlank { null },
                    row.optString("album").ifBlank { null },row.optLong("duration").takeIf { it > 0 })
            }
        }
    }
}

fun interface MetadataProvider {
    suspend fun search(query: MatchQuery): List<Candidate>
    suspend fun searchIfCurrent(query: MatchQuery, current: suspend () -> Boolean) =
        if (current()) search(query) else emptyList()
}

fun missingFields(enabled: Boolean, requested: Set<Field>, missing: Set<Field>, locked: Set<Field>) =
    if (enabled) requested.intersect(missing) - locked else emptySet()

class MatchRunner(private val db: TingyuDatabase,private val provider: MetadataProvider) {
    private data class Request(val query: MatchQuery, val revision: Long, val fields: Set<Field>,
                               val versions: Map<String,Long>, val generation: String?)
    private val pending = ConcurrentHashMap<Pair<String,Request>,CompletableDeferred<List<Candidate>>>()

    private suspend fun request(id: String, fields: Set<Field>, keyword: String?): Request? {
        if (db.cache().setting("online") != "true") return null
        val track = db.library().track(id)?.takeIf { it.state == "ready" } ?: return null
        val file = db.metadata().file(id) ?: return null
        val choices = db.metadata().choices(id)
        val missing = buildSet {
            if (track.album.isNullOrBlank()) add(Field.Album)
            if (track.artist.isNullOrBlank()) add(Field.Artist)
            if (file.source(Field.Title).contains("待确认")) add(Field.Title)
        }
        val allowed = missingFields(true,fields,missing,choices.filter { it.manual }.map { it.asChoice().field }.toSet())
        if (allowed.isEmpty()) return null
        if (keyword.isNullOrBlank() && !file.canQueryTitle(track.title)) return null
        val query = MatchQuery.safe(keyword?.ifBlank { null } ?: track.title,track.artist) ?: return null
        return Request(query,file.fileRevision,allowed,choices.associate { it.field to it.revision },db.cache().setting("onlineEpoch"))
    }

    suspend fun search(id: String,fields: Set<Field>,keyword: String? = null): List<Candidate> {
        val before = db.withTransaction { request(id,fields,keyword) } ?: return emptyList()
        val key = id to before
        val promise = CompletableDeferred<List<Candidate>>()
        pending.putIfAbsent(key,promise)?.let { return it.await() }
        try {
            val result = perform(id,before,fields,keyword)
            promise.complete(result)
            return result
        } catch (e: Throwable) {
            promise.completeExceptionally(e)
            throw e
        } finally { pending.remove(key,promise) }
    }

    private suspend fun perform(id: String,before: Request,fields: Set<Field>,keyword: String?): List<Candidate> {
        val token = java.util.UUID.randomUUID().toString()
        db.settings().put(SettingEntity("request.$id",token,false))
        suspend fun current() = db.cache().setting("request.$id") == token && request(id,fields,keyword) == before
        val results = provider.searchIfCurrent(before.query) { db.withTransaction { current() } }
            .filter { c -> before.fields.any { c.value(it) != null } }.take(8)
        return db.withTransaction {
            if (!current()) return@withTransaction emptyList()
            val list = JSONArray()
            results.forEach { list.put(it.json()) }
            db.settings().put(SettingEntity("match.$id.${before.revision}",list.toString(),false))
            results
        }
    }
}
