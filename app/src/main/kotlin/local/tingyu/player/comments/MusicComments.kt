package local.tingyu.player.comments

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import local.tingyu.player.metadata.CloudHttp
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

private val netHttp = CloudHttp("https://music.163.com/")
private val kgHttp = CloudHttp()
private val netAvatar = Regex("""https?://(p[1-9]\.music\.126\.net/[\w./=-]+)""")
private val kgAvatar = Regex("""https?://((?:imge|singerimg)\.kugou\.com/[\w./=-]+)""")

internal class MusicAccessException : IOException("评论访问受限，可前往原平台查看")

internal class MusicComments(
    private val request: suspend (String) -> String = {
        val http = if (it.startsWith("https://music.163.com/")) netHttp else kgHttp
        http.read(it).decodeToString()
    },
) {
    suspend fun load(target: CommentTarget, sort: CommentSort): CommentPage {
        val net = when (target.site) {
            CommentSite.NetEase -> {
                require(target.id.matches(Regex("[1-9][0-9]{0,17}")) && sort != CommentSort.Mixed)
                true
            }
            CommentSite.KuGou -> {
                require(target.id.matches(Regex("[a-fA-F0-9]{32}")))
                false
            }
            CommentSite.Bili -> error("请使用视频评论")
        }
        // 酷狗普通列表混排新旧评论，不能从当前页推断全站点赞或时间排行。
        val ranking = if (net) sort else CommentSort.Mixed
        val rows = linkedMapOf<String,SongComment>()
        var offset = 0
        var notice: String? = null
        for (page in 1..3) {
            currentCoroutineContext().ensureActive()
            val hot = ranking == CommentSort.Hot
            val url = if (net) {
                val path = if (hot) "hotcomments" else "comments"
                "https://music.163.com/api/v1/resource/$path/R_SO_4_${target.id}?limit=50&offset=$offset"
            } else {
                "https://mcomment.kugou.com/index.php?r=commentsv2/getCommentWithLike" +
                    "&code=fc4be23b4e972707f36b8a828a93ba8a&extdata=${target.id}&p=$page&pagesize=50"
            }
            try {
                val data = read(url)
                val key = when {
                    !net -> "list"
                    hot -> "hotComments"
                    else -> "comments"
                }
                val ok = if (net) data.number("code") == 200L else
                    data.number("status") == 1L && data.number("err_code") == 0L
                val list = data[key]?.takeIf { it.isJsonArray }?.asJsonArray
                if (!ok) throw MusicAccessException()
                if (list == null) throw IOException("评论暂不可用")
                val more = if (net) data.value(if (hot) "hasMore" else "more") == "true"
                    else page < data.number("maxPage")
                val total = data.number(if (net) "total" else "count")
                if (list.size() == 0 && (more || page > 1 || total > 0)) throw MusicAccessException()
                val before = rows.size
                for (item in list) {
                    if (!item.isJsonObject) continue
                    val row = parse(item.asJsonObject,net) ?: continue
                    rows.putIfAbsent(row.id,row)
                    if (rows.size == 50) break
                }
                offset += list.size()
                if (list.size() == 0 || rows.size == 50 || !more) break
                if (page == 3 || (page > 1 && rows.size == before && rows.isNotEmpty())) {
                    notice = "仅加载了部分主评论，可前往原平台查看"
                    break
                }
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                if (rows.isEmpty()) throw failure
                notice = "未能加载后续评论，已保留当前结果"
                break
            }
        }
        if (rows.isEmpty() && offset > 0) throw IOException("暂时无法读取主评论")
        return CommentPage(ranking,rows.values.toList(),notice)
    }

    private suspend fun read(url: String): JsonObject {
        val raw = try { request(url) } catch (e: IOException) {
            if (e.message in listOf("HTTP 401","HTTP 403","HTTP 412","HTTP 429")) throw MusicAccessException()
            throw e
        }
        try {
            return JsonParser.parseString(raw).takeIf { it.isJsonObject }?.asJsonObject
                ?: throw IOException("评论格式异常")
        } catch (_: JsonParseException) {
            throw IOException("评论格式异常")
        }
    }

    private fun parse(row: JsonObject, net: Boolean): SongComment? {
        if (row.number(if (net) "parentCommentId" else "pid") > 0 ||
            row.number("is_reply") > 0 || row.number("is_ad") > 0) return null
        val id = row.value(if (net) "commentId" else "id")
        val text = row.value("content")
        if (id.isBlank() || id.length > 32 || id.any { it !in '0'..'9' } || text.isBlank()) return null
        if (net) {
            val user = row["user"] as? JsonObject
            return SongComment(id,user?.value("nickname").orEmpty().ifBlank { "匿名用户" },text,
                row.number("time"),row.value("likedCount").toLongOrNull() ?: -1L,row.replies("replyCount"),
                netAvatar.avatar(user?.value("avatarUrl").orEmpty()))
        }
        val like = row["like"] as? JsonObject
        val time = try {
            LocalDateTime.parse(row.value("addtime").replace(' ','T')).atZone(ZoneId.of("Asia/Shanghai"))
                .toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) { 0L }
        val likes = like?.value("likenum")?.toLongOrNull() ?: like?.value("count")?.toLongOrNull() ?: -1L
        return SongComment(id,row.value("user_name").ifBlank { "匿名用户" },text,time,likes,
            row.replies("reply_num"),kgAvatar.avatar(row.value("user_pic")))
    }

    private fun JsonObject.value(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
    private fun JsonObject.number(key: String) = value(key).toLongOrNull() ?: 0L
    private fun JsonObject.replies(key: String) = value(key).toIntOrNull() ?: -1
    private fun Regex.avatar(url: String) = matchEntire(url)?.groupValues?.get(1)?.let { "https://$it" }
}
