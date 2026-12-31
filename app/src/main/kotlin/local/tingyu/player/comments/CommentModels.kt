package local.tingyu.player.comments

enum class CommentSite(val label: String) { NetEase("网易云"), KuGou("酷狗"), Bili("B 站") }
enum class CommentSort(val label: String) { Hot("热门"), Latest("最新"), Mixed("综合") }

data class CommentTarget(
    val site: CommentSite, val id: String, val title: String, val subtitle: String,
    val cover: String? = null, val aid: Long? = null,
)

data class SongComment(
    val id: String, val author: String, val text: String, val timeMs: Long,
    val likes: Long, val replies: Int, val avatar: String? = null,
)

data class CommentPage(val sort: CommentSort, val rows: List<SongComment>, val notice: String? = null)
