package local.tingyu.player.backup

import com.google.gson.*
import local.tingyu.player.playback.AudioSettings
import local.tingyu.player.ui.theme.Appearance
import com.google.gson.stream.*
import local.tingyu.player.db.*
import local.tingyu.player.metadata.MAX_METADATA_CHARS
import local.tingyu.player.ui.settings.LyricStyle
import java.util.UUID
import java.io.*

object BackupCodec {
    const val MAX_BYTES = 32*1024*1024
    private const val LIMIT = 100000
    private val gson = GsonBuilder().serializeNulls().setStrictness(Strictness.STRICT).create()
    private val digest = Regex("[a-f0-9]{64}")

    fun validate(b: BackupV1) {
        fun id(s: String) = require(s.length == 36 && UUID.fromString(s).toString() == s)
        fun unique(ids: List<String>) {
            require(ids.size <= LIMIT && ids.distinct().size == ids.size)
            ids.forEach(::id)
        }
        require(b.formatVersion == 1 && b.exportedAt >= 0)
        id(b.sourceLibrary)
        require(b.events.size <= LIMIT) { "历史超过 10 万条" }
        unique(b.tracks.map { it.id })
        unique(b.events.map { it.eventId })
        unique(b.favorites.map { it.trackId })
        unique(b.playlists.map { it.id })
        val keys = b.tracks.mapTo(hashSetOf()) { it.id }
        for (t in b.tracks) {
            require(t.title.isNotBlank() && (t.duration == null || t.duration > 0))
            require(t.title.length <= MAX_METADATA_CHARS && t.artist.orEmpty().length <= MAX_METADATA_CHARS &&
                t.album.orEmpty().length <= MAX_METADATA_CHARS && t.edition.orEmpty().length <= MAX_METADATA_CHARS)
            require(t.digest == null || digest.matches(t.digest))
        }
        for (f in b.favorites) require(f.trackId in keys && f.addedAt >= 0)
        require(b.playlists.sumOf { it.tracks.size.toLong() } <= LIMIT)
        for (p in b.playlists) {
            require(p.name.length <= MAX_METADATA_CHARS && p.name.isNotBlank() && p.tracks.all { it in keys })
            unique(p.tracks)
        }
        for (e in b.events) {
            require(e.trackId in keys && e.startedAt >= 0 && e.coveredMs >= 0)
            require(e.durationMs == null || e.durationMs > 0 && e.coveredMs <= e.durationMs)
            require(e.qualifiedAt == null || e.qualifiedAt >= e.startedAt)
            require(e.endedAt == null || e.endedAt >= (e.qualifiedAt ?: e.startedAt))
        }
        for ((name,value) in b.settings) {
            require(value.length <= 512)
            when (name) {
                "lyrics" -> LyricStyle.decode(value)
                "audio" -> require(AudioSettings.decode(value).portable().encode() == value)
                "appearance" -> require(Appearance.decode(value).encode() == value)
                else -> error("备份中包含未知设置")
            }
        }
    }

    fun encode(b: BackupV1): String {
        validate(b)
        val raw = gson.toJson(b)
        require(raw.toByteArray().size <= MAX_BYTES) { "备份超过 32 MiB" }
        return raw
    }

    fun decode(text: String): BackupV1 {
        require(text.length <= MAX_BYTES && text.toByteArray().size <= MAX_BYTES) { "备份超过 32 MiB" }
        return decode(StringReader(text))
    }

    // 边读取边限制原始字节数，避免在内存里同时展开整份字节、字符和 JSON。
    fun decode(input: InputStream, checkActive: () -> Unit = {}): BackupV1 {
        val stream = object : FilterInputStream(input) {
            var remaining = MAX_BYTES
            private fun consume(count: Int) {
                remaining -= count
                require(remaining >= 0) { "备份超过 32 MiB" }
            }
            override fun read(): Int {
                checkActive()
                return super.read().also { if (it >= 0) consume(1) }
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                checkActive()
                return super.read(buffer,offset,minOf(length,remaining+1)).also { if (it > 0) consume(it) }
            }
        }
        return decode(InputStreamReader(stream,Charsets.UTF_8.newDecoder()))
    }

    // 流式逐条读取。结构只允许协议内的对象和数组，额外嵌套、重复键和隐式类型转换均拒绝。
    private fun decode(input: Reader): BackupV1 {
        val reader = JsonReader(input).apply { strictness = Strictness.STRICT }
        fun string(): String {
            require(reader.peek() == JsonToken.STRING)
            return reader.nextString().also { require(it.length <= MAX_METADATA_CHARS) }
        }
        fun number(): Long {
            require(reader.peek() == JsonToken.NUMBER)
            return reader.nextString().toLong()
        }
        fun <T> array(read: () -> T): List<T> {
            reader.beginArray()
            val list = ArrayList<T>()
            while (reader.hasNext()) {
                require(list.size < LIMIT)
                list.add(read())
            }
            reader.endArray()
            return list
        }
        fun fields(read: (String) -> Unit) {
            reader.beginObject()
            val keys = mutableSetOf<String>()
            while (reader.hasNext()) {
                val key = reader.nextName()
                require(keys.add(key))
                read(key)
            }
            reader.endObject()
        }
        fun row(vararg allowed: String): Map<String,Any?> {
            val data = mutableMapOf<String,Any?>()
            fields { key ->
                require(key in allowed)
                data[key] = when (reader.peek()) {
                    JsonToken.NUMBER -> number()
                    JsonToken.STRING -> string()
                    JsonToken.NULL -> { reader.nextNull(); null }
                    else -> error("字段类型错误")
                }
            }
            require(data.size == allowed.size)
            return data
        }
        var source: String? = null
        var time: Long? = null
        var tracks: List<BackupTrack>? = null
        var playlists: List<BackupList>? = null
        var favorites: List<FavoriteEntity>? = null
        var events: List<PlayEventEntity>? = null
        var settings: Map<String,String>? = null
        var version: Long? = null
        var members = 0
        fields { key ->
            when (key) {
                "formatVersion" -> version = number()
                "sourceLibrary" -> source = string()
                "exportedAt" -> time = number()
                "tracks" -> tracks = array {
                    val r = row("id","title","artist","album","edition","duration","digest")
                    BackupTrack(r["id"] as String,r["title"] as String,r["artist"] as String?,r["album"] as String?,
                        r["edition"] as String?,r["duration"] as Long?,r["digest"] as String?)
                }
                "favorites" -> favorites = array {
                    val r = row("trackId","addedAt")
                    FavoriteEntity(r["trackId"] as String,r["addedAt"] as Long)
                }
                "events" -> events = array {
                    val r = row("eventId","trackId","startedAt","qualifiedAt","endedAt","durationMs","coveredMs")
                    PlayEventEntity(r["eventId"] as String,r["trackId"] as String,r["startedAt"] as Long,
                        r["qualifiedAt"] as Long?,r["endedAt"] as Long?,r["durationMs"] as Long?,r["coveredMs"] as Long)
                }
                "playlists" -> playlists = array {
                    var id: String? = null
                    var name: String? = null
                    var ids: List<String>? = null
                    fields { k ->
                        when (k) {
                            "id" -> id = string()
                            "name" -> name = string()
                            "tracks" -> ids = array { require(++members <= LIMIT); string() }
                            else -> error("未知歌单字段")
                        }
                    }
                    BackupList(id!!,name!!,ids!!)
                }
                "settings" -> settings = buildMap { fields { k -> require(k in setOf("lyrics","audio","appearance")); put(k,string()) } }
                else -> error("未知备份字段")
            }
        }
        require(version == 1L && reader.peek() == JsonToken.END_DOCUMENT)
        return BackupV1(source!!,time!!,tracks!!,favorites!!,playlists!!,events!!,settings!!).also(::validate)
    }
}
