package local.tingyu.player.metadata

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.db.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

fun FieldChoiceEntity.asChoice() = FieldChoice(Field.entries.first { it.key == field },
    sourceRef?.takeIf { manual }?.let { SourceRef(it,source) }, revision)

fun MediaFileEntity.tags() = JSONObject(rawTags ?: "{}")
fun MediaFileEntity.source(field: Field) = tags().optString(field.key + "Source","未知")
fun MediaFileEntity.facts(): FileFacts = tags().let { json ->
    fun tag(key: String) = json.optString(key).ifBlank { null }
    FileFacts(displayName,tag("title"),tag("artist"),tag("album"),format,sampleRate,bitDepth)
}

class MetadataRepository(
    private val context: Context, private val db: TingyuDatabase, private val cache: AssetCache,
) {
    private val dao = db.metadata()
    private val reader = FlacReader(context)
    private val sidecars = SidecarAccess(context,db)
    private val resolver = context.contentResolver

    suspend fun refresh(force: Boolean) = withContext(Dispatchers.IO) {
        val files = db.library().observeFiles().first()
        val tracks = db.library().observeReady().first().associateBy { it.trackId }
        for (file in files) {
            val track = tracks[file.trackId] ?: continue
            if (force || !file.tags().has("gainChecked") || file.tags().has("sidecar")) index(file,track)
        }
        // 摘要只用于本地恢复。先发布轻量索引，逐个读文件并让出执行机会。
        for (file in files) {
            val track = tracks[file.trackId] ?: continue
            if (track.contentDigest != null) continue
            yield()
            val hash = try {
                val digest = MessageDigest.getInstance("SHA-256")
                resolver.openInputStream(file.uri.toUri())?.use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer,0,n)
                    }
                } ?: continue
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (e: Exception) { ensureActive(); continue }
            db.withTransaction {
                if (dao.file(file.trackId)?.fileRevision == file.fileRevision)
                    db.library().track(file.trackId)?.let { db.library().put(it.copy(contentDigest = hash)) }
            }
        }
    }

    suspend fun reindex(id: String) = withContext(Dispatchers.IO) {
        val file = dao.file(id) ?: return@withContext
        index(file,db.library().track(id) ?: return@withContext)
    }

    private suspend fun index(file: MediaFileEntity, track: TrackEntity) {
        val embedded = runCatching { reader.read(file.uri.toUri()).copy(name = file.displayName) }.getOrNull()
        val facts = embedded ?: FileFacts(file.displayName,track.title,track.artist,track.album)
        val sides = try { sidecars.find(file,track) }
            catch (e: Exception) { currentCoroutineContext().ensureActive(); emptyMap() }
        db.withTransaction {
            val id = file.trackId
            if (dao.file(id)?.fileRevision != file.fileRevision) return@withTransaction
            val current = db.library().track(id) ?: return@withTransaction
            val choices = dao.choices(id)
            val resolved = LocalResolver.resolve(facts,choices.map { it.asChoice() })
            val tags = JSONObject().put("fingerprint",file.tags().optString("fingerprint"))
                .put("gainChecked",true).put("gain",facts.replayGain).put("peak",facts.replayPeak)
                .put("title",facts.title).put("artist",facts.artist).put("album",facts.album)
            for ((field,value) in resolved.fields) {
                // MediaStore 的回退标题可能是文件名。读标签失败时只供显示，手选后再用于查询。
                var source = if (embedded == null && field == Field.Title && !value.locked)
                    "系统 · 待确认" else value.source
                if (value.value == null && field in sides) {
                    source = "同目录"
                    tags.put(field.key+"Uri",sides[field].toString()).put("sidecar",true)
                }
                val online = choices.find { it.field == field.key && it.channel != null }
                if (online != null && (online.manual || source == "未知")) source = online.cloudLabel
                tags.put(field.key+"Source",source)
            }
            val duration = facts.durationMs ?: current.durationMs
            val updated = current.copy(title = resolved.title, artist = resolved.artist, album = resolved.album,
                edition = FilenameParser.version.find(resolved.title)?.groupValues?.get(1),
                sortKey = resolved.title.lowercase(), durationMs = duration)
            if (updated != current) db.library().put(updated)
            val updatedFile = file.copy(format = facts.format, sampleRate = facts.sampleRate, bitDepth = facts.bitDepth,
                bitrate = facts.bitrate ?: duration?.takeIf { it > 0 }?.let { file.bytes * 8000 / it },
                rawTags = tags.toString())
            if (updatedFile != file) db.library().put(updatedFile)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(file: MediaFileEntity, field: Field): Flow<ByteArray?> =
        dao.observe(file.trackId).map { rows -> rows.find { it.field == field.key } }
            .distinctUntilChanged().flatMapLatest { choice ->
                if (choice?.channel != null && (choice.manual || file.source(field) == choice.cloudLabel)) {
                    val key = choice.cloudKey(file)
                    db.settings().observe("epoch.${key.kind}").map { cache.get(key) }
                } else flowOf(readLocal(file,field,choice))
            }.flowOn(Dispatchers.IO)

    private suspend fun readLocal(file: MediaFileEntity, field: Field, choice: FieldChoiceEntity?): ByteArray? {
        val kind = if (field == Field.Cover) CacheKind.Cover else CacheKind.Lyrics
        val epoch = cache.epoch(kind)
        val source = file.source(field)
        val key = AssetKey(kind,file.trackId,file.fileRevision,"$source:${choice?.revision ?: 0}")
        if (choice?.manual != true && source == "内嵌") cache.get(key)?.let { return it }
        val bytes = try {
            when {
                choice?.manual == true && choice.source == "text" -> choice.sourceRef?.toByteArray()
                choice?.manual == true && choice.source == "embedded" -> {
                    val other = dao.file(choice.sourceRef.orEmpty())
                    other?.takeIf { db.library().track(it.trackId)?.state == "ready" }?.let {
                        val facts = reader.read(it.uri.toUri())
                        if (kind == CacheKind.Cover) facts.picture else facts.lyrics?.toByteArray()
                    }
                }
                choice?.manual == true -> readDocument(Uri.parse(choice.sourceRef),kind)
                source == "同目录" -> readDocument(Uri.parse(file.tags().getString(field.key+"Uri")),kind)
                source == "内嵌" -> reader.read(file.uri.toUri()).let {
                    if (kind == CacheKind.Cover) it.picture else it.lyrics?.toByteArray()
                }
                else -> null
            }
        } catch (e: Exception) { currentCoroutineContext().ensureActive(); null }
        if (bytes != null && choice?.manual != true && source == "内嵌") {
            try {
                cache.putIfCurrent(key,epoch,bytes) {
                    dao.file(file.trackId)?.fileRevision == file.fileRevision &&
                        dao.choices(file.trackId).find { it.field == field.key } == choice
                }
            } catch (_: java.io.IOException) { /* 缓存写入失败时仍可展示 */ }
        }
        return bytes
    }

    fun readDocument(uri: Uri, kind: CacheKind): ByteArray {
        require(uri.scheme == "content")
        val max = if (kind == CacheKind.Cover) 16*1024*1024 else 1024*1024
        return requireNotNull(resolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(out.size()+n <= max)
                out.write(buffer,0,n)
            }
            require(out.size() > 0)
            out.toByteArray()
        }
    }
}
