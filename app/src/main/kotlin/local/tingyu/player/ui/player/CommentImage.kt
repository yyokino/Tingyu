package local.tingyu.player.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.*
import local.tingyu.player.metadata.CloudHttp

private val thumbnailPath = Regex(
    """(?:https?:)?//(p[1-9]\.music\.126\.net|(?:imge|singerimg)\.kugou\.com|i[0-9]\.hdslb\.com)(/[\w./@=,+~-]+)"""
)

internal fun commentImageUrl(raw: String?): String? {
    if (raw == null || raw.length > 1024) return null
    val (host,path) = thumbnailPath.matchEntire(raw.substringBefore('?'))?.destructured ?: return null
    if (".." in path) return null
    val size = if (host.endsWith(".music.126.net")) "?param=192y192" else ""
    return "https://$host$path$size"
}

private class Thumbnails : LruCache<String, Bitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

// 每个 CloudHttp 串行限速，两个通道只用于按需加载当前列表的小图。
private val images = listOf(CloudHttp(),CloudHttp())
@Volatile private var thumbnails = Thumbnails()

internal fun clearCommentImages() {
    // 进行中的请求仍然写入旧实例，不会把已清理的头像重新放回缓存。
    thumbnails = Thumbnails()
}

private suspend fun thumbnail(url: String): Bitmap? = withContext(Dispatchers.IO) {
    val bytes = images[url.hashCode() and 1].cover(url) ?: return@withContext null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    bounds.inJustDecodeBounds = false
    bounds.inSampleSize = 1
    while (maxOf(bounds.outHeight,bounds.outWidth) / bounds.inSampleSize > 256) bounds.inSampleSize *= 2
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
}

@Composable
internal fun CommentImage(raw: String?, placeholder: @Composable () -> Unit) {
    val url = remember(raw) { commentImageUrl(raw) }
    if (url == null) {
        placeholder()
        return
    }
    val cache = thumbnails
    key(url,cache) {
        val image by produceState<Bitmap?>(cache.get(url)) {
            if (value == null) {
                try {
                    value = thumbnail(url)?.also { cache.put(url,it) }
                } catch (_: Exception) {
                    ensureActive()
                }
            }
        }
        val bitmap = image
        if (bitmap != null) Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
        else placeholder()
    }
}
