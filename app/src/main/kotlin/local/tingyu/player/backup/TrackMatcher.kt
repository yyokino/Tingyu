package local.tingyu.player.backup

object TrackMatcher {
    fun unique(t: BackupTrack, source: List<BackupTrack>, target: List<BackupTrack>): String? {
        val digest = t.digest ?: return null
        if (source.singleOrNull { it.digest == digest } == null) return null
        return target.singleOrNull { it.digest == digest }?.id
    }
}
