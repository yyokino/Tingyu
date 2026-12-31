package local.tingyu.player.playback

data class Entry(
    val id: String, val key: String, val title: String, val durationMs: Long?,
    val artist: String? = null,
)

data class PlaybackState(
    val deadline: Long? = null,
    val stopAtEnd: Boolean = false,
    val timerCancellation: Long = 0,
    val connected: Boolean = false,
    val sessionId: String = "",
    val entryId: String? = null,
    val title: String = "",
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val isPlaying: Boolean = false,
    val wantsPlay: Boolean = false,
    val canNext: Boolean = false,
    val error: String? = null,
    val queue: List<Entry> = emptyList(),
    val mode: PlayMode = PlayMode.Ordered,
    val revision: Long = 0,
    val sampledAt: Long = 0,
)

sealed interface PlaybackCommand {
    data class Play(val keys: List<String>, val index: Int = 0, val overlapMs: Long = 0,
                    val gapless: Boolean = true, val mode: PlayMode? = null,
                    val preferences: Boolean = false) : PlaybackCommand
    data object Pause : PlaybackCommand
    data object Resume : PlaybackCommand
    data object Next : PlaybackCommand
    data object Previous : PlaybackCommand
    data class Seek(val ms: Long) : PlaybackCommand
    data class Sleep(val delayMs: Long?) : PlaybackCommand
    data class StopAtEnd(val enabled: Boolean) : PlaybackCommand
}

sealed interface PlaybackEvent {
    data object Tick : PlaybackEvent
    data object Pause : PlaybackEvent
    data object Play : PlaybackEvent
    data object Interrupt : PlaybackEvent
    data object ResumeFocus : PlaybackEvent
    data class Seek(val ms: Long) : PlaybackEvent
    data class Skip(val offset: Int) : PlaybackEvent
    data class Ended(val loadId: Long, val transitionId: Long) : PlaybackEvent
}

data class ChannelSample(
    val loadId: Long = 0, val entryId: String = "", val positionMs: Long = 0,
    val advancing: Boolean = false, val gain: Float = 0f, val ready: Boolean = false,
    val ended: Boolean = false, val failed: Boolean = false, val durationMs: Long? = null,
    val trackId: String = "",
)

interface AudioChannel {
    fun load(items: List<Entry>, index: Int, start: Long, loadId: Long)
    fun updateQueue(items: List<Entry>, index: Int): Boolean = false
    fun play()
    fun pause()
    fun seek(ms: Long)
    fun gain(value: Float)
    fun clear()
    fun sample(): ChannelSample
}
