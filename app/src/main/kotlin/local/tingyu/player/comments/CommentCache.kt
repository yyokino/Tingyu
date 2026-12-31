package local.tingyu.player.comments

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal data class CommentSnapshot(val saved: Long, val page: CommentPage, val withLogin: Boolean = false) {
    fun fresh(now: Long, hasLogin: Boolean = false): Boolean {
        val ttl = if (page.sort == CommentSort.Hot) 86_400_000L else 600_000L
        return withLogin == hasLogin && now - saved in 0L until ttl
    }
}

// 缓存只按已校验的平台资源标识共享，不接受文件名、原始链接或外部传入的目录。
internal class CommentCache(private val root: File) {
    private val mutex = Mutex()
    private val gson = Gson()
    @Volatile var epoch = 0L
        private set

    private fun file(target: CommentTarget,sort: CommentSort): File {
        requireNotNull(target.url())
        return File(root,"${target.site}-${target.id}-$sort.json")
    }

    private suspend fun <T> locked(block: () -> T) = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    suspend fun read(target: CommentTarget,sort: CommentSort): CommentSnapshot? = locked {
        val path = file(target,sort)
        if (path.length() !in 1..1_048_576L) return@locked null
        runCatching {
            gson.fromJson(path.readText(),CommentSnapshot::class.java).takeIf {
                it.saved > 0 && it.page.sort == sort && it.page.rows.size in 1..50 &&
                    it.page.rows.all { row -> row.id.isNotBlank() && row.author.isNotBlank() && row.text.isNotBlank() }
            }
        }.getOrNull()
    }

    suspend fun put(target: CommentTarget,snapshot: CommentSnapshot,expected: Long) = locked {
        if (epoch != expected) return@locked
        val path = file(target,snapshot.page.sort)
        if (snapshot.page.rows.isEmpty()) {
            if (snapshot.page.notice == null && path.exists() && !path.delete()) throw IOException("旧列表未清理")
            return@locked
        }
        val bytes = gson.toJson(snapshot).toByteArray()
        if (bytes.size > 1_048_576) return@locked
        root.mkdirs()
        val temp = File(root,"pending")
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(path)) throw IOException("评论缓存写入失败")
        } finally { temp.delete() }
        var kept = 0L
        root.listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
            kept += it.length()
            if (kept > 16L * 1024 * 1024) it.delete()
        }
    }

    suspend fun size(): Long = locked { root.listFiles()?.sumOf { it.length() } ?: 0L }
    suspend fun clear() = clearFiles { true }
    suspend fun clearVideos() = clearFiles { it.name.startsWith("Bili-") }

    private suspend fun clearFiles(include: (File) -> Boolean) = locked {
        epoch++
        root.listFiles()?.filter(include)?.forEach {
            if (!it.delete() && it.exists()) throw IOException("清理评论缓存失败")
        }
        Unit
    }
}

internal fun CommentTarget.url(): String? = when (site) {
    CommentSite.NetEase -> if (id.matches(Regex("[1-9][0-9]{0,17}"))) "https://music.163.com/song?id=$id" else null
    CommentSite.KuGou -> if (id.matches(Regex("[a-fA-F0-9]{32}"))) "https://www.kugou.com/song/#hash=$id" else null
    CommentSite.Bili -> if (id.matches(Regex("BV[0-9A-Za-z]{10}"))) "https://www.bilibili.com/video/$id/" else null
}
