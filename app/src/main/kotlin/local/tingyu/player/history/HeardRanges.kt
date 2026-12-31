package local.tingyu.player.history

data class HeardRange(val startMs: Long, val endMs: Long) {
    init { require(startMs >= 0 && endMs > startMs) }
}

object HeardRanges {
    fun coveredMs(ranges: List<HeardRange>): Long {
        var end = 0L
        var covered = 0L
        for (r in ranges.sortedBy { it.startMs }) {
            covered += (r.endMs - maxOf(end, r.startMs)).coerceAtLeast(0)
            end = maxOf(end, r.endMs)
        }
        return covered
    }
}
