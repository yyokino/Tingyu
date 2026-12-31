package local.tingyu.player.metadata

import local.tingyu.player.db.TrackEntity

internal fun localMatches(
    tracks: List<TrackEntity>, target: TrackEntity?, query: String, cover: Boolean = false,
    available: (TrackEntity) -> Boolean,
): List<TrackEntity> {
    fun base(title: String) = FilenameParser.version.replace(title, "").trim().lowercase()
    val name = target?.title?.let(::base)
    val words = query.trim().split(Regex("""\s+"""))
    return tracks.asSequence().filter { it.trackId != target?.trackId }.filter { t ->
        val info = listOfNotNull(t.title, t.artist, t.edition, t.album).joinToString(" ")
        words.all { info.contains(it, ignoreCase = true) } && available(t)
    }.sortedWith(compareByDescending<TrackEntity> {
        cover && it.album != null && it.album == target?.album && (it.albumArtist ?: it.artist) != null &&
            (it.albumArtist ?: it.artist) == (target.albumArtist ?: target.artist)
    }.thenByDescending { base(it.title) == name }
        .thenByDescending { it.artist != null && it.artist == target?.artist }
        .thenByDescending { it.title.equals(target?.title, ignoreCase = true) }
        .thenBy { if (it.durationMs == null || target?.durationMs == null) Long.MAX_VALUE
            else kotlin.math.abs(it.durationMs - target.durationMs) })
        .take(20).toList()
}
