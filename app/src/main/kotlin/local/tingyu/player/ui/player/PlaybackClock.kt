package local.tingyu.player.ui.player

import local.tingyu.player.playback.PlaybackState

object PlaybackClock {
    fun positionMs(state: PlaybackState, nowMs: Long): Long {
        val elapsed = if (state.isPlaying) (nowMs - state.sampledAt).coerceIn(0, 300) else 0
        return (state.positionMs + elapsed).coerceIn(0L, state.durationMs ?: Long.MAX_VALUE)
    }
}
