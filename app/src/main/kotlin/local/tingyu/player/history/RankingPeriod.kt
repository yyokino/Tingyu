package local.tingyu.player.history

import java.time.ZonedDateTime

enum class RankingPeriod(val label: String) {
    Week("本周"), Month("本月"), Total("累计");

    fun bounds(now: ZonedDateTime = ZonedDateTime.now()): Pair<Long, Long> {
        if (this == Total) return Long.MIN_VALUE to Long.MAX_VALUE
        val date = now.toLocalDate()
        val start = if (this == Week) date.minusDays(date.dayOfWeek.value - 1L) else date.withDayOfMonth(1)
        val end = if (this == Week) start.plusWeeks(1) else start.plusMonths(1)
        return start.atStartOfDay(now.zone).toInstant().toEpochMilli() to
            end.atStartOfDay(now.zone).toInstant().toEpochMilli()
    }
}
