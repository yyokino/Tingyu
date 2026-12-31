package local.tingyu.player.library

import android.icu.text.Transliterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import local.tingyu.player.db.*
import local.tingyu.player.history.RankingPeriod

enum class Category(val label: String) {
    Added("最近添加"), Songs("单曲"), Artists("歌手"), Albums("专辑"), Recent("最近播放"), Ranking("播放排行")
}

data class LibraryRow(val id: String, val title: String, val tracks: List<TrackEntity>,
                      val initial: String, val plays: Long? = null)

class LibraryRepository(private val db: TingyuDatabase) {
    val removed = db.library().removed()
    suspend fun remove(id: String) = db.settings().put(SettingEntity("removed.$id", "true", false))
    suspend fun restore(id: String) = db.library().restoreTrack(id)

    private val pinyin by lazy { Transliterator.getInstance("Han-Latin; Latin-ASCII") }
    private fun letter(name: String): String {
        val key = NameIndex.initial(name)
        if (key != "#" || name.firstOrNull()?.let { Character.UnicodeScript.of(it.code) } != Character.UnicodeScript.HAN)
            return key
        return NameIndex.initial(synchronized(pinyin) { pinyin.transliterate(name.take(1)) })
    }

    fun observe(category: Category, query: String, period: RankingPeriod = RankingPeriod.Week): Flow<List<LibraryRow>> {
        val history = category == Category.Recent || category == Category.Ranking
        val tracks = if (history) db.library().observeAll() else db.library().observeReady()
        val (start, end) = period.bounds()
        val ranks = if (category == Category.Ranking) db.history().ranking(start, end) else flowOf(emptyList())
        val recent = if (category == Category.Recent) db.history().recent() else flowOf(emptyList())
        // 播放进度持久化也会触发历史表通知，仅在查询结果变化时重建列表。
        return combine(tracks.distinctUntilChanged(), ranks.distinctUntilChanged(),
            recent.distinctUntilChanged()) { all, ranking, starts ->
            val needle = query.trim()
            val filtered = all.filter { t -> needle.isEmpty() ||
                listOfNotNull(t.title, t.artist, t.album, t.albumArtist).any { it.contains(needle, true) }
            }
            fun row(t: TrackEntity, plays: Long? = null) = LibraryRow(t.trackId, t.title, listOf(t), letter(t.title), plays)
            val byId = filtered.associateBy { it.trackId }
            when (category) {
                Category.Songs -> NameIndex.ordered(filtered.map { row(it) })
                Category.Added -> filtered.sortedWith(compareByDescending<TrackEntity> { it.firstAddedAt }
                    .thenBy { it.trackId }).map { row(it) }
                Category.Recent -> starts.mapNotNull { byId[it]?.let { t -> row(t) } }
                Category.Ranking -> ranking.mapNotNull { r -> byId[r.trackId]?.let { row(it, r.plays) } }
                Category.Artists -> NameIndex.ordered(filtered.groupBy { it.artist ?: "未知歌手" }
                    .map { (artist, group) -> LibraryRow(artist, artist, group, letter(artist)) })
                Category.Albums -> NameIndex.ordered(filtered.groupBy { t ->
                    val artist = t.albumArtist ?: t.artist
                    if (artist == null || t.album == null) t.trackId else "${artist.length}:$artist${t.album}"
                }.map { (key, group) ->
                    val name = group.first().album ?: "未知专辑"
                    LibraryRow(key, name, group, letter(name))
                })
            }
        }.flowOn(Dispatchers.Default)
    }
}
