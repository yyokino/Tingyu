package local.tingyu.player.comments

import android.webkit.CookieManager
import android.webkit.WebStorage
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import local.tingyu.player.metadata.CloudHttp
import java.net.URI
import kotlin.coroutines.resume

internal const val BILI_LOGIN = "https://passport.bilibili.com/h5-app/passport/login"
private const val STATUS = "https://api.bilibili.com/x/web-interface/nav"
private val endpoints = setOf("/x/web-interface/nav","/x/web-interface/search/type","/x/web-interface/view","/x/v2/reply")
private val pages = setOf("passport.bilibili.com","search.bilibili.com","www.bilibili.com","m.bilibili.com")

private fun secureUri(url: String) = runCatching { URI(url) }.getOrNull()?.takeIf {
    it.scheme == "https" && it.host != null && it.rawAuthority == it.host
}

internal fun biliSessionUrl(url: String) = secureUri(url)?.let {
    it.host == "api.bilibili.com" && it.rawPath in endpoints
} == true

internal fun biliPageAllowed(url: String) = secureUri(url)?.host in pages

internal fun biliLoginConfirmed(body: String) = runCatching {
    val root = JsonParser.parseString(body).asJsonObject
    val login = root.getAsJsonObject("data").getAsJsonPrimitive("isLogin")
    root["code"].asString == "0" && login.isBoolean && login.asBoolean
}.getOrDefault(false)

// 仅复用听屿内 B 站官方网页建立的会话。由 WebView 保存，在发请求时按目标 URL 读取。
internal object BiliSession {
    private val client = CloudHttp(cookies = ::forRequest)
    private val loginCookie = Regex("""(?:^|;\s*)SESSDATA=[^;\s]+""")

    fun forRequest(url: String): String? {
        if (!biliSessionUrl(url)) return null
        return runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            ?.takeIf { loginCookie.containsMatchIn(it) && '\r' !in it && '\n' !in it }
    }

    suspend fun saved() = withContext(Dispatchers.IO) { forRequest(STATUS) != null }

    suspend fun read(url: String) = client.read(url).decodeToString()

    suspend fun verify() = withContext(Dispatchers.IO) {
        if (!saved()) return@withContext false
        CookieManager.getInstance().flush()
        biliLoginConfirmed(read(STATUS))
    }

    // 听屿内仅 B 站使用 WebView，不涉及系统浏览器和其他应用。
    suspend fun clear() {
        withContext(Dispatchers.Main) {
            WebStorage.getInstance().deleteAllData()
            suspendCancellableCoroutine { continuation ->
                CookieManager.getInstance().removeAllCookies { continuation.resume(Unit) }
            }
        }
        withContext(Dispatchers.IO) {
            CookieManager.getInstance().flush()
            check(!saved())
        }
    }
}
