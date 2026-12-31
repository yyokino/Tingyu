package local.tingyu.player.comments

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.tingyu.player.metadata.MatchQuery
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

private const val API = "https://api.bilibili.com/x"
private const val BV = "BV1[0-9A-Za-z]{9}"
private const val BAD_INPUT = "请输入歌名、BV 号或 B 站视频链接"
private const val LIMITED = "B 站暂未开放这组评论，可稍后重试或查看原视频。"
private const val NO_DATA = "B 站暂时无法返回资料，请稍后重试"
private val videoId = Regex(BV)
private val markup = Regex("<[^>]*>")
private val videoLink = Regex("""https://(?:(?:www|m)\.)?bilibili\.com/video/($BV|av[1-9]\d{0,17})/?(?:[?#].*)?""")
private val shortLink = Regex("""https://b23\.tv/([A-Za-z0-9]{3,32})/?(?:[?#].*)?""")
private val picture = Regex("""(?:https?:)?//(i\d\.hdslb\.com/bfs/[\w./-]+)""")

internal class BiliAccessException(message: String) : IOException(message)

internal fun biliVideoSelection(url: String): String? = videoLink.matchEntire(url)?.groupValues?.get(1)
    ?.takeIf { videoId.matches(it) }

// 仅向 b23.tv 请求一次，不跟随重定向。返回地址还须匹配视频链接白名单。
private suspend fun shortDestination(url: String) = withContext(Dispatchers.IO) {
    val conn = URL(url).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 6000
        conn.readTimeout = 8000
        if (conn.responseCode !in 300..399) throw IOException()
        conn.getHeaderField("Location") ?: throw IOException()
    } finally { conn.disconnect() }
}

internal class BiliComments(
    private val request: suspend (String) -> String = BiliSession::read,
    private val redirect: suspend (String) -> String = ::shortDestination,
) {
    private suspend fun data(path: String, limited: String): JsonObject {
        val raw = try { request("$API/$path") } catch (e: IOException) {
            when (e.message) {
                "HTTP 401" -> throw BiliAccessException("请登录 B 站，已有登录可能已过期。")
                "HTTP 403","HTTP 412","HTTP 429" -> throw BiliAccessException(limited)
                "HTTP 404" -> throw IOException("视频不存在或已失效")
                else -> throw IOException("无法连接 B 站，请检查网络后重试")
            }
        }
        val json = try { JsonParser.parseString(raw).asJsonObject } catch (_: JsonParseException) {
            throw IOException(NO_DATA)
        } catch (_: IllegalStateException) { throw IOException(NO_DATA) }
        when (json.string("code")) {
            "0" -> return json.obj("data") ?: throw IOException(NO_DATA)
            "-101" -> throw BiliAccessException("请登录 B 站，已有登录可能已过期。")
            "-352","-403","-412","-799" -> throw BiliAccessException(limited)
            "-404","62002" -> throw IOException("视频不存在或已失效")
            "12002" -> throw IOException("该视频评论区已关闭")
            else -> throw IOException(NO_DATA)
        }
    }

    private suspend fun reference(text: String): String? {
        val link = Regex("""https?://\S+""").find(text)?.value?.trimEnd('。','，','」','】','）')
        if (link == null) {
            if (videoId.matches(text)) return text
            if (text.startsWith("BV") || MatchQuery.safe(text,null) == null) throw IOException(BAD_INPUT)
            return null
        }
        val key = shortLink.matchEntire(link)?.groupValues?.get(1)
        val url = if (key == null) link else try { redirect("https://b23.tv/$key") } catch (_: IOException) {
            throw IOException("短链接暂时无法解析，请粘贴 BV 号")
        }
        return videoLink.matchEntire(url)?.groupValues?.get(1) ?: throw IOException(BAD_INPUT)
    }

    suspend fun search(input: String): List<CommentTarget> {
        val text = input.trim()
        if (text.isBlank() || text.length > 2048) throw IOException(BAD_INPUT)
        val id = reference(text)
        if (id != null) {
            val query = if (id.startsWith("av")) "aid=" + id.drop(2) else "bvid=$id"
            val result = try {
                data("web-interface/view?$query","视频资料暂不可用，请稍后重试")
            } catch (e: BiliAccessException) {
                if (!videoId.matches(id)) throw e
                return listOf(CommentTarget(CommentSite.Bili,id,id,"视频资料暂不可用 · 可查看原视频"))
            }
            val target = candidate(result)
            if (target == null || id != target.id && id != "av" + target.aid) throw IOException("请核对视频链接或 BV 号")
            return listOf(target)
        }
        val query = URLEncoder.encode(text,"UTF-8").replace("+","%20")
        val result = data("web-interface/search/type?search_type=video&keyword=$query&page=1",
            "搜索暂时受限，可用「网页搜索」选择视频，也可输入 BV 号。")
        val rows = result["result"]?.takeIf { it.isJsonArray }?.asJsonArray ?: throw IOException(NO_DATA)
        return rows.asSequence().mapNotNull { if (it.isJsonObject) candidate(it.asJsonObject) else null }
            .distinctBy { it.id }.take(20).toList()
    }

    private fun candidate(row: JsonObject): CommentTarget? {
        val id = row.string("bvid").takeIf { videoId.matches(it) } ?: return null
        val aid = row.number("aid")?.takeIf { it > 0 } ?: return null
        val rawTitle = row.string("title")
        if (rawTitle.length > 2048) return null
        val title = rawTitle.replace(markup,"").replace("&amp;","&").trim()
        if (title.isBlank()) return null
        val author = row.obj("owner")?.string("name") ?: row.string("author")
        val time = row.string("duration")
        if (author.length > 256 || time.length > 32) return null
        val duration = time.toIntOrNull()?.let { (it/60).toString() + ":" + (it%60).toString().padStart(2,'0') } ?: time
        val details = listOf(author,duration).filter { it.isNotBlank() }.joinToString(" · ")
        return CommentTarget(CommentSite.Bili,id,title,details,row.image("pic"),aid)
    }

    suspend fun load(target: CommentTarget,sort: CommentSort): CommentPage {
        if (target.site != CommentSite.Bili || !videoId.matches(target.id)) throw IOException(BAD_INPUT)
        val aid = target.aid ?: search(target.id).single().aid ?: throw BiliAccessException(LIMITED)
        if (aid <= 0 || sort == CommentSort.Mixed) throw IOException(BAD_INPUT)
        val order = if (sort == CommentSort.Hot) 1 else 0
        val result = linkedMapOf<String,SongComment>()
        var notice: String? = null
        // 按赞或时间读取主评论。匿名首页有时只给三条，不能把它当作完整榜单。
        for (n in 1..3) {
            val data = try { data("v2/reply?type=1&oid=$aid&pn=$n&ps=20&sort=$order",LIMITED) }
            catch (e: IOException) {
                if (result.isEmpty()) throw e
                notice = "仅加载了部分评论，可刷新重试。"
                break
            }
            val page = data.obj("page")
            val rows = data["replies"]?.takeIf { it.isJsonArray }?.asJsonArray
            val size = page?.number("size") ?: 0L
            val count = page?.number("count") ?: -1L
            if (size <= 0 || rows == null || rows.size() == 0) {
                if (size > 0 && count == 0L && page?.number("acount") == 0L) break
                if (result.isEmpty()) throw BiliAccessException(LIMITED)
                notice = LIMITED
                break
            }
            val before = result.size
            for (item in rows) {
                if (!item.isJsonObject) continue
                val row = comment(item.asJsonObject,aid) ?: continue
                result.putIfAbsent(row.id,row)
                if (result.size == 50) break
            }
            if (result.isEmpty()) throw BiliAccessException(LIMITED)
            if (result.size == 50 || result.size.toLong() == count) break
            if (rows.size() < size || result.size == before || n == 3) {
                notice = "B 站仅返回了部分评论。"
                break
            }
        }
        return CommentPage(sort,result.values.toList(),notice)
    }

    private fun comment(row: JsonObject,aid: Long): SongComment? {
        if (row.number("oid") != aid || row.number("root") != 0L) return null
        val id = row.number("rpid")?.takeIf { it > 0 } ?: return null
        val text = row.obj("content")?.string("message")?.takeIf { it.isNotBlank() } ?: return null
        val member = row.obj("member")
        val author = member?.string("uname").orEmpty().ifBlank { "B 站用户" }
        val seconds = row.number("ctime")?.takeIf { it in 1..Long.MAX_VALUE/1000 } ?: 0L
        return SongComment(id.toString(),author,text,seconds*1000,
            row.number("like") ?: -1L,row.string("rcount").toIntOrNull() ?: -1,member?.image("avatar"))
    }

    private fun JsonObject.string(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
    private fun JsonObject.number(key: String) = string(key).toLongOrNull()
    private fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.image(key: String) = picture.matchEntire(string(key))?.groupValues?.get(1)?.let { "https://$it" }
}
