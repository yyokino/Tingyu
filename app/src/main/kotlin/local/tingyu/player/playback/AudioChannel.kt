package local.tingyu.player.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import local.tingyu.player.library.MediaRow

@UnstableApi
internal class ExoChannel(
    private val context: Context,
    private val resolve: (String) -> MediaRow?,
    private val changed: () -> Unit,
) : AudioChannel {
    private var player: ExoPlayer? = null
    private var token = 0L
    private var volume = 1f
    private var settings = AudioSettings()
    private var level: TrackLevel? = null
    private var effects: AudioEffects? = null
    private var sessionId = 0
    var support = EffectSupport()
        private set
    private var items = emptyList<Entry>()
    val key get() = items.getOrNull(player?.currentMediaItemIndex ?: -1)?.key

    fun apply(settings: AudioSettings, level: TrackLevel?) {
        val exo = player ?: return
        val session = exo.audioSessionId
        if (session != sessionId || settings != this.settings || effects == null) {
            if (session != sessionId) {
                effects?.release()
                effects = null
                sessionId = session
            }
            this.settings = settings
            val processor = effects ?: AudioEffects(session).also { effects = it }
            support = processor.apply(settings)
        }
        this.level = level
        gain(volume)
    }

    override fun load(items: List<Entry>, index: Int, start: Long, loadId: Long) {
        this.items = items
        level = null
        token = loadId
        val exo = player ?: ExoPlayer.Builder(context)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().also {
                player = it
                it.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (player === this@ExoChannel.player) changed()
                    }
                })
            }
        exo.volume = volume
        exo.setMediaItems(items.map { entry ->
            MediaItem.Builder().setMediaId(entry.id).setUri(resolve(entry.key)?.uri ?: android.net.Uri.EMPTY).build()
        }, index, start)
        exo.prepare()
    }

    override fun updateQueue(items: List<Entry>, index: Int): Boolean {
        val exo = player ?: return false
        if (exo.currentMediaItem?.mediaId != items[index].id) return false
        fun media(entry: Entry) = MediaItem.Builder().setMediaId(entry.id).setUri(resolve(entry.key)?.uri ?: android.net.Uri.EMPTY).build()
        this.items = items
        val at = exo.currentMediaItemIndex
        exo.removeMediaItems(at + 1, exo.mediaItemCount)
        exo.removeMediaItems(0, at)
        exo.addMediaItems(0, items.take(index).map(::media))
        exo.addMediaItems(items.drop(index + 1).map(::media))
        return true
    }

    override fun play() { player?.play() }
    override fun pause() { player?.pause() }
    override fun seek(ms: Long) { player?.seekTo(ms) }
    override fun gain(value: Float) {
        volume = value.coerceIn(0f, 1f)
        val scaled = GainPolicy.gain(volume, 1f, level?.factor ?: 1f, level?.peak) * support.headroom
        if (player?.volume != scaled) player?.volume = scaled
    }
    override fun clear() {
        effects?.release()
        effects = null
        items = emptyList()
        level = null
        val old = player
        player = null
        old?.release()
    }

    override fun sample(): ChannelSample {
        val p = player ?: return ChannelSample()
        return ChannelSample(
            token, p.currentMediaItem?.mediaId.orEmpty(), p.currentPosition.coerceAtLeast(0),
            p.isPlaying, p.volume, p.playbackState == Player.STATE_READY,
            p.playbackState == Player.STATE_ENDED, p.playerError != null, p.duration.takeIf { it > 0 },
        )
    }
}
