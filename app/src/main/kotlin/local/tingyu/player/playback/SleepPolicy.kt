package local.tingyu.player.playback

enum class SleepDecision { Continue, Expire, StopAtEnd, CancelBinding }

class SleepPolicy {
    var deadline: Long? = null
    var boundEntry: String? = null

    fun evaluate(nowElapsedMs: Long, currentEntry: String?, event: PlaybackEvent): SleepDecision = when {
        deadline?.let { it <= nowElapsedMs } == true -> SleepDecision.Expire
        boundEntry == null -> SleepDecision.Continue
        boundEntry != currentEntry -> SleepDecision.CancelBinding
        event is PlaybackEvent.Ended -> SleepDecision.StopAtEnd
        else -> SleepDecision.Continue
    }
}
