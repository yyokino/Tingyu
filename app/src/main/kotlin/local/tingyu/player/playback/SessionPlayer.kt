package local.tingyu.player.playback

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures

@UnstableApi
internal class SessionPlayer(
    private val engine: PlaybackCoordinator,
    private val send: (PlaybackEvent) -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var entries: List<Entry>? = null
    private var timeline = Timeline.EMPTY
    private var displayed: Entry? = null
    private var cover: ByteArray? = null
    private var lyric: String? = null
    private var metadata = MediaMetadata.EMPTY

    private fun Entry.info() = MediaMetadata.Builder().setTitle(title).setArtist(artist)
        .setExtras(android.os.Bundle().apply { putString("track", key) })

    override fun getState(): State {
        val commands = Player.Commands.Builder().addAll(
            COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA,
            COMMAND_GET_AUDIO_ATTRIBUTES, COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_PREPARE, COMMAND_RELEASE,
        )
        val current = engine.current
        if (current != null) {
            commands.addAll(COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            if (engine.canNext) {
                commands.addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            }
            if (current.durationMs != null) commands.add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        }
        if (entries !== engine.queue) {
            entries = engine.queue
            val items = engine.queue.map { entry ->
                val info = entry.info().build()
                MediaItemData.Builder(entry.id)
                    .setMediaItem(MediaItem.Builder().setMediaId(entry.id).setMediaMetadata(info).build())
                    .setMediaMetadata(info)
                    .setIsSeekable(entry.durationMs != null)
                    .setDurationUs(entry.durationMs?.times(1000) ?: C.TIME_UNSET)
                    .build()
            }
            timeline = State.Builder().setPlaylist(items).build().timeline
        }
        val sample = engine.sample
        val status = when {
            current == null -> STATE_IDLE
            engine.ended -> STATE_ENDED
            sample.ready -> STATE_READY
            else -> STATE_BUFFERING
        }
        return State.Builder()
            .setAvailableCommands(commands.build())
            .setRepeatMode(if (engine.wrapManual)
                REPEAT_MODE_ALL else REPEAT_MODE_OFF)
            .setPlaylist(timeline,Tracks.EMPTY,metadata)
            .setCurrentMediaItemIndex(if (current == null) C.INDEX_UNSET else engine.index)
            .setContentPositionMs(sample.positionMs)
            .setPlaybackState(status)
            .setPlaybackSuppressionReason(if (engine.blocked) PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
                else PLAYBACK_SUPPRESSION_REASON_NONE)
            .setPlayWhenReady(engine.wantsPlay, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    fun publish(art: ByteArray?, line: String?) {
        // 仅更新当前元数据，不把图片和逐行歌词复制进播放队列。
        val current = engine.current
        if (current != displayed || art !== cover || line != lyric) {
            displayed = current
            cover = art
            lyric = line
            metadata = current?.info()?.apply {
                if (art != null) setArtworkData(art,MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                // 部分系统媒体卡片只读取 artist，忽略 displaySubtitle。队列仍保留原歌手。
                if (line != null) setDisplayTitle(current.title).setSubtitle(line).setArtist(line)
            }?.build() ?: MediaMetadata.EMPTY
        }
        invalidateState()
    }

    private fun dispatch(event: PlaybackEvent) = Futures.immediateVoidFuture().also { send(event) }
    override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
        dispatch(if (playWhenReady) PlaybackEvent.Play else PlaybackEvent.Pause)
    override fun handleStop() = dispatch(PlaybackEvent.Pause)
    override fun handlePrepare() = Futures.immediateVoidFuture()
    override fun handleRelease() = Futures.immediateVoidFuture()

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) =
        dispatch(when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> PlaybackEvent.Skip(1)
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> PlaybackEvent.Skip(-1)
            else -> PlaybackEvent.Seek(positionMs.coerceAtLeast(0))
        })
}
