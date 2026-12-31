package local.tingyu.player.metadata

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.tingyu.player.db.*
import java.io.IOException
import java.util.UUID

enum class CloudMode { Legacy, Multi }

internal val FieldChoiceEntity.channel get() = CloudChannel.entries.find { it.key == source }
internal val FieldChoiceEntity.cloudLabel get() = requireNotNull(channel).label + if (manual) " · 手选" else ""
internal fun FieldChoiceEntity.cloudKey(file: MediaFileEntity) =
    AssetKey(if (field == Field.Cover.key) CacheKind.Cover else CacheKind.Lyrics,
        trackId,file.fileRevision,"$source:$sourceRef:$revision")

fun TrackEntity.identity() = SongIdentity(title,artist,durationMs)

data class CloudDraft(
    val file: MediaFileEntity, val song: CloudSong, val assets: Map<Field,ByteArray>,
    val previous: Map<String,FieldChoiceEntity>, val epochs: Map<Field,Long>,
    val failed: Set<Field>, val generation: String?,
)

class CloudMatch(
    private val db: TingyuDatabase, private val cache: AssetCache, private val source: SongSource = NetEase,
    private val secondary: CloudSource = KuGou(),
) {
    private val autoLock = Mutex()
    private val setting = "neteaseAuto"
    // 旧版本仅授权原渠道。用户主动开启多渠道后才允许后台使用备用服务。
    val mode = db.settings().observe(setting).map {
        val value = it?.valueJson
        when {
            value == null || value == "off" -> null
            value.startsWith("multi:") -> CloudMode.Multi
            else -> CloudMode.Legacy
        }
    }.distinctUntilChanged()
    val enabled = mode.map { it != null }.distinctUntilChanged()

    suspend fun toggle(on: Boolean) {
        db.settings().put(SettingEntity(setting,if (on) "multi:" + UUID.randomUUID() else "off",true))
    }

    suspend fun lookup(input: String): List<CloudSong> = withContext(Dispatchers.IO) {
        val words = input.trim()
        val id = cloudSongId(words)
        if (id != null) listOfNotNull(source.detail(id))
        else {
            require(MatchQuery.safe(words,null) != null && !words.contains("163.com",true))
            val searches = listOf(source,secondary).map { provider ->
                async {
                    try { provider.search(words) }
                    catch (_: Exception) { ensureActive(); null }
                }
            }.awaitAll()
            val matches = searches.filterNotNull().flatten()
            if (matches.isEmpty() && null in searches) throw IOException("查询失败")
            matches
        }
    }

    suspend fun preview(file: MediaFileEntity, song: CloudSong): CloudDraft =
        fetch(file,song,setOf(Field.Lyrics,Field.Cover),db.metadata().choices(file.trackId),null)

    private suspend fun fetch(file: MediaFileEntity, song: CloudSong, fields: Set<Field>,
                              previous: List<FieldChoiceEntity>, generation: String?): CloudDraft = withContext(Dispatchers.IO) {
        val epochs = fields.associateWith { cache.epoch(if (it == Field.Cover) CacheKind.Cover else CacheKind.Lyrics) }
        val provider = when (song.channel) {
            CloudChannel.NetEase -> source
            CloudChannel.KuGou -> secondary
        }
        val failed = mutableSetOf<Field>()
        val assets = mutableMapOf<Field,ByteArray>()
        for (field in fields) {
            ensureActive()
            if (generation != null && generation != db.cache().setting(setting)) break
            try {
                val bytes = if (field == Field.Lyrics) provider.lyrics(song.id) else provider.cover(song)
                if (bytes != null && bytes.isNotEmpty()) assets[field] = bytes
            } catch (_: Exception) {
                ensureActive()
                failed += field
            }
        }
        CloudDraft(file,song,assets,previous.associateBy { it.field },epochs,failed,generation)
    }

    // 每个字段的绑定与缓存索引在同一个 Room 事务提交。迟到的结果不覆盖新选择。
    suspend fun apply(draft: CloudDraft, fields: Set<Field>): Set<Field> {
        val saved = mutableSetOf<Field>()
        val id = draft.file.trackId
        val dao = db.metadata()
        for (field in fields) {
            val data = draft.assets[field] ?: continue
            val previous = draft.previous[field.key]
            val choice = FieldChoiceEntity(id,field.key,draft.song.channel.key,draft.song.id,
                draft.generation == null || previous?.manual == true,(previous?.revision ?: 0L) + 1)
            val written = cache.putIfCurrent(choice.cloudKey(draft.file),draft.epochs.getValue(field),data) {
                val file = dao.file(id) ?: return@putIfCurrent false
                if (file.fileRevision != draft.file.fileRevision || db.library().track(id)?.state != "ready" ||
                    dao.choices(id).find { it.field == field.key } != previous) return@putIfCurrent false
                if (draft.generation != null && (db.cache().setting(setting) != draft.generation ||
                    file.source(field) != draft.file.source(field))) return@putIfCurrent false
                dao.put(choice)
                val tags = file.tags().put(field.key+"Source",choice.cloudLabel)
                db.library().put(file.copy(rawTags = tags.toString()))
                true
            }
            if (written) saved += field
        }
        return saved
    }

    // 自动查询只为当前曲补缺。清缓存后优先按已确认的 ID 恢复，不重新猜版本。
    suspend fun fill(id: String): Set<Field> = withContext(Dispatchers.IO) {
        autoLock.withLock {
            val generation = db.cache().setting(setting)?.takeUnless { it == "off" } ?: return@withLock emptySet()
            val file = db.metadata().file(id) ?: return@withLock emptySet()
            val track = db.library().track(id)?.takeIf { it.state == "ready" } ?: return@withLock emptySet()
            val previous = db.metadata().choices(id)
            val need = mutableSetOf<Field>()
            for (field in listOf(Field.Lyrics,Field.Cover)) {
                val old = previous.find { it.field == field.key }
                if (old?.channel != null && (old.manual || file.source(field) == old.cloudLabel)) {
                    if (cache.get(old.cloudKey(file)) == null) need += field
                } else if (old?.manual != true && file.source(field) == "未知") need += field
            }
            if (need.isEmpty()) return@withLock emptySet()
            val identity = track.identity()
            val canSearch = !track.artist.isNullOrBlank() && file.canQueryTitle(track.title) &&
                MatchQuery.safe(track.title,track.artist) != null
            val saved = mutableSetOf<Field>()
            var failed = false
            suspend fun resolve(block: suspend () -> CloudSong?): CloudSong? = try {
                if (generation == db.cache().setting(setting)) block() else null
            } catch (_: Exception) {
                ensureActive()
                failed = true
                null
            }
            suspend fun save(song: CloudSong, fields: Set<Field>) {
                val draft = fetch(file,song,fields,previous,generation)
                saved += apply(draft,fields)
                if (draft.failed.isNotEmpty()) failed = true
            }

            val bindings = previous.filter { it.channel != null }.associateBy { it.field }
            // 优先沿用已选录音，旧版仅绑定酷狗歌词时也能补回同版封面。
            val channels = when {
                !generation.startsWith("multi:") -> listOf(CloudChannel.NetEase)
                bindings[Field.Lyrics.key]?.channel == CloudChannel.KuGou ->
                    listOf(CloudChannel.KuGou,CloudChannel.NetEase)
                else -> listOf(CloudChannel.NetEase,CloudChannel.KuGou)
            }
            for (channel in channels) {
                val known = bindings.values.filter { it.channel == channel }.mapNotNull { it.sourceRef }.distinct()
                // 已绑定字段清缓存后只能按原渠道和标识恢复，未绑定字段才允许跨渠道补缺。
                val groups = (need - saved).filter { field ->
                    val bound = bindings[field.key]
                    bound == null || bound.channel == channel
                }.groupBy { bindings[it.key]?.sourceRef ?: known.singleOrNull() }
                for ((ref,fields) in groups) {
                    val song = resolve {
                        when {
                            ref == null && canSearch && known.isEmpty() -> {
                                val provider = if (channel == CloudChannel.NetEase) source else secondary
                                identity.automatic(provider.search(identity.keywords()))
                            }
                            ref == null -> null
                            channel == CloudChannel.NetEase -> ref.toLongOrNull()?.let { source.detail(it) }
                            Field.Cover in fields && canSearch ->
                                secondary.search(identity.keywords()).find { it.id == ref }
                            else -> null
                        }
                    }
                    if (song != null) {
                        save(song,fields.toSet())
                    } else if (channel == CloudChannel.KuGou && ref != null && Field.Lyrics in fields) {
                        // 即使搜索失效，已有 hash 仍能独立恢复歌词。
                        save(CloudSong(ref,track.title,track.artist.orEmpty(),track.album.orEmpty(),
                            track.durationMs,channel = channel),setOf(Field.Lyrics))
                    }
                }
            }
            if (failed && saved.isEmpty()) throw IOException("匹配失败")
            saved
        }
    }
}
