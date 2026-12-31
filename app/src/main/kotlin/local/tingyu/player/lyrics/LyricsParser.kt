package local.tingyu.player.lyrics

object LyricsParser {
    private const val MAX_LINE = 4096
    private const val MAX_ROWS = 10_000
    private const val TIME = """(\d{1,4}):([0-5]\d)(?:[.:](\d{1,3}))?"""
    private val stamp = Regex("""\[$TIME]""")
    private val word = Regex("""<$TIME>""")
    private val offsetTag = Regex("""(?i)\[offset:([+-]?\d{1,8})]""")
    private val metadata = Regex("""(?i)^\[(ar|al|ti|by|offset|length|re|ve|au):.*]$""")
    private fun ms(match: MatchResult) = match.groupValues.run {
        get(1).toLong()*60000 + get(2).toLong()*1000 + get(3).padEnd(3,'0').toLong()
    }
    fun parse(raw: String?): LyricsTimeline {
        val text = raw.orEmpty().removePrefix("\uFEFF")
        val shift = offsetTag.find(text)?.groupValues?.get(1)?.toLong() ?: 0
        val rows = sortedMapOf<Long,LyricLine>()
        val plain = mutableListOf<LyricLine>()
        // 同一行可以有多个时间戳，按展开后的显示量限制，避免放大排版及粤拼计算开销。
        var remaining = 1024 * 1024
        for (line in text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !metadata.matches(it) }) {
            if (line.length > 16 * 1024) return LyricsTimeline(emptyList())
            val times = stamp.findAll(line).take(100).toList()
            if (times.isEmpty()) {
                if (line.length > MAX_LINE || plain.size >= MAX_ROWS) return LyricsTimeline(emptyList())
                plain += LyricLine(null,line)
                continue
            }
            val body = line.substring(times.last().range.last+1).trim()
            val marks = word.findAll(body).toList()
            val content = word.replace(body,"")
            if (content.isBlank()) continue
            remaining -= content.length * times.size
            if (content.length > MAX_LINE || remaining < 0) return LyricsTimeline(emptyList())
            var removed = 0
            val words = marks.mapIndexedNotNull { i,mark ->
                removed += mark.value.length
                val end = marks.getOrNull(i+1)?.range?.first ?: body.length
                if (end <= mark.range.last+1) null else (ms(mark)-shift) to (end-removed)
            }.takeIf { it.size > 1 && it.zipWithNext().all { (a,b) -> a.first < b.first } }.orEmpty()
            for (stamp in times) {
                val time = (ms(stamp)-shift).coerceAtLeast(0)
                val old = rows[time]
                if (old == null) rows[time] = LyricLine(time,content,words = words)
                else if (content != old.text && old.translation == null) rows[time] = old.copy(translation = content)
            }
            if (rows.size > MAX_ROWS) return LyricsTimeline(emptyList())
        }
        return LyricsTimeline(if (rows.isEmpty()) plain else rows.values.toList())
    }
}
