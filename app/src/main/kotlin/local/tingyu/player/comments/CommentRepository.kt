package local.tingyu.player.comments

import com.google.gson.Gson
import kotlinx.coroutines.*
import local.tingyu.player.db.*
import local.tingyu.player.metadata.*
import java.io.IOException

internal data class CommentMatches(val candidates: List<CommentTarget>,val exact: CommentTarget? = null)

internal class CommentRepository(private val db: TingyuDatabase,val cache: CommentCache) {
    private val gson = Gson()
    private val videos = BiliComments()
    private val music = MusicComments()
    private val kuGou = KuGou()

    suspend fun bound(track: TrackEntity,site: CommentSite): CommentTarget? {
        val saved = db.cache().setting("comment.$site.${track.trackId}")
        if (saved != null) runCatching {
            gson.fromJson(saved,CommentTarget::class.java).takeIf {
                it.site == site && it.url() != null && it.title.isNotBlank() && it.subtitle.length <= 500
            }
        }.getOrNull()?.let { return it }
        if (site == CommentSite.Bili) return null
        val channel = if (site == CommentSite.NetEase) CloudChannel.NetEase else CloudChannel.KuGou
        val known = db.metadata().choices(track.trackId)
            .filter { it.channel == channel && (it.field == Field.Lyrics.key || it.field == Field.Cover.key) }
            .mapNotNull { it.sourceRef }.distinct().singleOrNull() ?: return null
        return CommentTarget(site,known,track.title,"沿用${site.label}歌词或封面来源 · ${track.artist.orEmpty()}")
            .takeIf { it.url() != null }
    }

    suspend fun choose(trackId: String,target: CommentTarget) {
        requireNotNull(target.url())
        db.settings().put(SettingEntity("comment.${target.site}.$trackId",gson.toJson(target),false))
    }

    suspend fun keywords(track: TrackEntity): String {
        if (db.metadata().file(track.trackId)?.canQueryTitle(track.title) != true ||
            MatchQuery.safe(track.title,track.artist) == null) return ""
        return listOfNotNull(track.title,track.artist).joinToString(" ").takeIf { it.length <= 180 }.orEmpty()
    }

    suspend fun search(track: TrackEntity,site: CommentSite,input: String): CommentMatches = withContext(Dispatchers.IO) {
        val text = input.trim()
        if (site == CommentSite.Bili) return@withContext CommentMatches(videos.search(text))
        val id = if (site == CommentSite.NetEase) cloudSongId(text) else null
        val songs = if (id != null) listOfNotNull(NetEase.detail(id)) else {
            require(MatchQuery.safe(text,null) != null && !text.contains("163.com",true))
            if (site == CommentSite.NetEase) NetEase.search(text) else kuGou.search(text)
        }
        val identity = track.identity()
        val exact = identity.automatic(songs)
        fun target(song: CloudSong): CommentTarget {
            val duration = song.duration?.let { "${it/60000}:" + ((it/1000)%60).toString().padStart(2,'0') }
            val subtitle = listOfNotNull(song.artist,song.album,duration).filter(String::isNotBlank).joinToString(" · ")
            return CommentTarget(site,song.id,song.title,subtitle,song.picture)
        }
        CommentMatches(songs.sortedByDescending(identity::exact).map(::target),exact?.let(::target))
    }

    suspend fun refresh(target: CommentTarget,sort: CommentSort): CommentSnapshot = withContext(Dispatchers.IO) {
        val epoch = cache.epoch
        val withLogin = target.site == CommentSite.Bili && BiliSession.saved()
        val page = if (target.site == CommentSite.Bili) videos.load(target,sort) else music.load(target,sort)
        ensureActive()
        val result = CommentSnapshot(System.currentTimeMillis(),page,withLogin)
        try {
            // 临时受限的结果不覆盖已有的完整列表。
            val previous = if (page.notice == null) null else cache.read(target,sort)
            if (previous == null || previous.withLogin != withLogin || previous.page.rows.size <= page.rows.size)
                cache.put(target,result,epoch)
        } catch (_: IOException) {
            return@withContext result.copy(page = page.copy(notice = listOfNotNull(page.notice,
                "本次未能保存离线评论").joinToString(" · ")))
        }
        result
    }
}
