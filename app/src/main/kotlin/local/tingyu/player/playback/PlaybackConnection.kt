package local.tingyu.player.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@UnstableApi
class PlaybackConnection(private val context: Context) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val mutable = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = mutable
    private var controller: MediaController? = null
    private var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var lastTimeline: androidx.media3.common.Timeline? = null
    private var entries = emptyList<Entry>()
    private val update = Runnable { refresh() }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val pending = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    if (controller === this@PlaybackConnection.controller) refresh()
                }

                override fun onDisconnected(controller: MediaController) {
                    if (controller === this@PlaybackConnection.controller) disconnect()
                }
            }).buildAsync()
        future = pending
        pending.addListener({
            if (future === pending) {
                controller = runCatching { pending.get() }.getOrNull()
                controller?.addListener(this)
                if (controller == null) {
                    future = null
                    mutable.value = PlaybackState(error = "连接失败，请重试")
                } else refresh()
            }
        }, context.mainExecutor)
    }

    fun disconnect() {
        handler.removeCallbacks(update)
        controller?.removeListener(this)
        controller = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
        mutable.value = PlaybackState()
    }

    override fun onEvents(player: Player, events: Player.Events) = refresh()

    private fun refresh() {
        val c = controller ?: return
        handler.removeCallbacks(update)
        val extras = c.sessionExtras
        val entryId = c.currentMediaItem?.mediaId
        val position = if (!c.playWhenReady && entryId != null && entryId == extras.getString(EXTRA_PAUSED_ENTRY)) {
            extras.getLong(EXTRA_PAUSED_POSITION)
        } else c.currentPosition
        if (c.currentTimeline !== lastTimeline) {
            lastTimeline = c.currentTimeline
            entries = List(c.mediaItemCount) { index ->
                val item = c.getMediaItemAt(index)
                val info = item.mediaMetadata
                Entry(item.mediaId, info.extras?.getString("track").orEmpty(),
                    info.title?.toString().orEmpty(), null, info.artist?.toString())
            }
        }
        mutable.value = PlaybackState(
            deadline = extras.getLong("deadline").takeIf { it > 0 },
            stopAtEnd = extras.getBoolean("stopAtEnd"),
            timerCancellation = extras.getLong("timerCancellation"),
            sampledAt = android.os.SystemClock.elapsedRealtime(), queue = entries,
            revision = extras.getLong("revision"),
            mode = PlayMode.entries.getOrNull(extras.getInt("mode")) ?: PlayMode.Ordered,
            connected = c.isConnected && extras.getBoolean("initialized"), sessionId = extras.getString("instance").orEmpty(),
            entryId = entryId, title = c.mediaMetadata.title?.toString().orEmpty(),
            positionMs = position.coerceAtLeast(0), durationMs = c.duration.takeIf { it > 0 },
            isPlaying = c.isPlaying, wantsPlay = c.playWhenReady, canNext = c.hasNextMediaItem(),
            error = extras.getString("error") ?: c.playerError?.message,
        )
        if (c.isPlaying) handler.postDelayed(update, 150)
    }

    fun play(trackIds: List<String>, startIndex: Int, mode: PlayMode? = null) =
        send(PlaybackCommand.Play(trackIds.toList(), startIndex, mode = mode, preferences = true))

    fun playSearchHit(key: String) {
        val c = controller ?: return
        sendLocal(c, Bundle().apply {
            putString("action", "search")
            putString("key", key)
        })
    }

    fun edit(action: QueueAction) {
        val c = controller ?: return
        val args = Bundle().apply {
            putLong("revision", state.value.revision)
            putString("action", when (action) {
                is QueueAction.Move -> { putString("id", action.id); putString("target", action.target); "move" }
                is QueueAction.Remove -> { putString("id", action.id); "remove" }
                is QueueAction.Insert -> { putString("key", action.entry.key); "insert" }
                is QueueAction.Mode -> { putInt("mode", action.mode.ordinal); "mode" }
                is QueueAction.Select -> { putString("id", action.id); "select" }
                QueueAction.Clear -> "clear"
                else -> return
            })
        }
        sendLocal(c, args)
    }

    fun send(command: PlaybackCommand) {
        val c = controller ?: return
        val args = Bundle()
        when (command) {
            PlaybackCommand.Pause -> return c.pause()
            PlaybackCommand.Resume -> return c.play()
            PlaybackCommand.Next -> args.putString("action", "next")
            PlaybackCommand.Previous -> args.putString("action", "previous")
            is PlaybackCommand.Seek -> return c.seekTo(command.ms)
            is PlaybackCommand.Play -> {
                args.putString("action", "play")
                args.putBoolean("preferences",command.preferences)
                command.mode?.let { args.putInt("mode", it.ordinal) }
                args.putStringArrayList("keys", ArrayList(command.keys))
                args.putInt("index", command.index)
                args.putLong("overlap", command.overlapMs)
                args.putBoolean("gapless", command.gapless)
            }
            is PlaybackCommand.Sleep -> {
                args.putString("action", "timer")
                args.putLong("ms", command.delayMs ?: 0)
            }
            is PlaybackCommand.StopAtEnd -> {
                args.putString("action", "end")
                args.putBoolean("enabled", command.enabled)
            }
        }
        sendLocal(c, args)
    }

    private fun sendLocal(c: MediaController, args: Bundle) {
        val result = c.sendCustomCommand(localCommand, args)
        result.addListener({
            if (controller === c && runCatching { result.get().resultCode }.getOrNull() != SessionResult.RESULT_SUCCESS) {
                mutable.value = mutable.value.copy(error = "操作失败，请检查音频权限、文件和音频焦点")
            }
        }, context.mainExecutor)
    }
}
