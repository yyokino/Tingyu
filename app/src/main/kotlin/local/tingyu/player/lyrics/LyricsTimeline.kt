package local.tingyu.player.lyrics

data class LyricLine(val ms: Long?, val text: String, val translation: String? = null,
                     val words: List<Pair<Long,Int>> = emptyList())
data class LyricsFrame(val index: Int, val highlight: Int)
class LyricsTimeline(val lines: List<LyricLine>) {
    val timed = lines.firstOrNull()?.ms != null
    fun frame(positionMs: Long, offsetMs: Long): LyricsFrame {
        if (!timed) return LyricsFrame(-1,0)
        val time = positionMs + offsetMs
        val at = lines.binarySearch { it.ms!!.compareTo(time) }.let { if (it < 0) -it-2 else it }
        return LyricsFrame(at,lines.getOrNull(at)?.words?.lastOrNull { it.first <= time }?.second ?: 0)
    }
}

fun seekMs(lineMs: Long, offsetMs: Long, durationMs: Long) = (lineMs-offsetMs).coerceIn(0,durationMs.coerceAtLeast(0))

internal val offsetRange = -60000L..60000L

fun alignmentOffset(lineMs: Long, positionMs: Long): Long? =
    (lineMs - positionMs).takeIf { it in offsetRange }
