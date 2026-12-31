package local.tingyu.player.playback

object TransitionPolicy {
    const val PRELOAD_MS = 3000L

    fun windowMs(requestMs: Long, aMs: Long?, bMs: Long?): Long {
        if (aMs == null || bMs == null) return 0
        return minOf(requestMs, aMs / 2, bMs / 2).takeIf { it >= 1000 } ?: 0
    }
}
