package local.tingyu.player.library

import android.content.Context
import android.net.Uri
import local.tingyu.player.db.MediaFileEntity
import org.json.JSONObject
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

// 本地绑定的轻量证据，不能作为跨设备去重摘要。FLAC 优先读不含标签的 STREAMINFO 音频标识。
object TrackIdentity {
    fun read(context: Context, uri: Uri): String? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            FileInputStream(fd.fileDescriptor).use { input ->
                val head = ByteArray(42)
                if (input.read(head) == 42 && String(head, 0, 4, Charsets.US_ASCII) == "fLaC" &&
                    head[4].toInt() and 127 == 0 && head.slice(26..41).any { it != 0.toByte() }) {
                    android.util.Base64.encodeToString(head.copyOfRange(26, 42), android.util.Base64.NO_WRAP)
                } else {
                    // 没有音频标识时不能只比较静音尾段。
                    if (input.channel.size() <= 0) return null
                    input.channel.position(0)
                    val digest = MessageDigest.getInstance("SHA-256")
                    val bytes = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        digest.update(bytes, 0, count)
                    }
                    android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
                }
            }
        }
    } catch (_: IOException) { null }

    fun evidence(row: MediaRow) = JSONObject().put("fingerprint", row.fingerprint).toString()
    fun fingerprint(file: MediaFileEntity) = file.rawTags?.let {
        JSONObject(it).optString("fingerprint").ifBlank { null }
    }
}
