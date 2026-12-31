package local.tingyu.player.metadata

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.tingyu.player.db.*
import java.io.File
import java.security.MessageDigest

enum class CacheKind { Cover, Lyrics, Wave }
data class AssetKey(val kind: CacheKind, val trackId: String, val revision: Long, val source: String, val spec: String = "v1") {
    val hash get() = MessageDigest.getInstance("SHA-256").digest(
        listOf(kind.name,trackId,revision.toString(),source,spec).joinToString("\u0000").toByteArray()
    ).joinToString("") { "%02x".format(it) }
}

class AssetCache(context: Context, private val db: TingyuDatabase) {
    private val root = File(context.filesDir,"assets")
    private val dao = db.cache()
    private val lock = Mutex()
    fun size(kind: CacheKind) = dao.size(kind.name)
    suspend fun epoch(kind: CacheKind) = dao.setting("epoch.$kind")?.toLong() ?: 0L
    suspend fun clear(kind: CacheKind) = withContext(Dispatchers.IO) {
        lock.withLock {
            db.settings().put(SettingEntity("epoch.$kind",(epoch(kind)+1).toString(),false))
            check(File(root,kind.name).deleteRecursively()) { "部分文件清理失败" }
            dao.clear(kind.name)
        }
    }
    suspend fun get(key: AssetKey) = withContext(Dispatchers.IO) {
        val hash = key.hash
        if (dao.entry(key.kind.name,hash) == null) return@withContext null
        runCatching { File(root,"${key.kind}/$hash").readBytes() }.getOrNull()
    }
    suspend fun putIfCurrent(key: AssetKey, epoch: Long, bytes: ByteArray,
                             valid: suspend () -> Boolean = { true }): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (epoch(key.kind) != epoch) return@withLock false
            val hash = key.hash
            val target = File(root,"${key.kind}/$hash")
            target.parentFile!!.mkdirs()
            val tmp = File.createTempFile("asset",".tmp",target.parentFile)
            try {
                tmp.writeBytes(bytes)
                db.withTransaction {
                    if (epoch(key.kind) != epoch || !valid()) return@withTransaction false
                    check(tmp.renameTo(target))
                    dao.put(CacheEntryEntity(key.kind.name,hash,"${key.kind}/$hash",bytes.size.toLong(),System.currentTimeMillis()))
                    true
                }
            } finally { tmp.delete() }
        }
    }
}
