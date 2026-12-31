package local.tingyu.player.metadata

import android.graphics.BitmapFactory
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.tingyu.player.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val TINGYU_USER_AGENT = "Tingyu/${BuildConfig.VERSION_NAME} (https://github.com/yyokino/Tingyu)"

internal class CloudHttp(
    private val referer: String? = null,
    private val cookies: ((String) -> String?)? = null,
) {
    private val mutex = Mutex()
    private var nextCall = 0L

    suspend fun cover(url: String): ByteArray? {
        val bytes = read(url,image = true)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        return bytes.takeIf { options.outWidth in 1..4096 && options.outHeight in 1..4096 }
    }

    suspend fun read(url: String, image: Boolean = false) = withContext(Dispatchers.IO) {
        val limit = if (image) 4 * 1024 * 1024 else 1024 * 1024
        mutex.withLock {
            delay((nextCall - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            ensureActive()
            nextCall = SystemClock.elapsedRealtime() + 350
            val conn = URL(url).openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                if (referer != null) conn.setRequestProperty("Referer",referer)
                if (!image) cookies?.invoke(url)?.let { conn.setRequestProperty("Cookie",it) }
                conn.setRequestProperty("User-Agent",TINGYU_USER_AGENT)
                if (conn.responseCode != 200) throw IOException("HTTP " + conn.responseCode)
                if (image && conn.contentType?.startsWith("image/") != true) throw IOException("图片不可用")
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > limit) throw IOException("资料过大")
                        out.write(buf,0,n)
                    }
                    out.toByteArray()
                }
            } finally { conn.disconnect() }
        }
    }
}
