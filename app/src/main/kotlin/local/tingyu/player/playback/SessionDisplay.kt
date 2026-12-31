package local.tingyu.player.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.AppContainer
import local.tingyu.player.lyrics.*
import local.tingyu.player.metadata.Field

/** 只订阅逻辑当前曲，交叠播放时跟随协调器在中点交接。 */
@OptIn(ExperimentalCoroutinesApi::class)
@androidx.media3.common.util.UnstableApi
internal class SessionDisplay(
    private val app: AppContainer,
    private val scope: CoroutineScope,
    private val engine: PlaybackCoordinator,
    private val player: SessionPlayer,
) {
    private val screen = LockScreenLyrics(app)
    private val visible = MutableStateFlow(screen.showing)
    private val lyrics = LyricsRepository(app.database,app.metadata)
    private var key: String? = null
    private var reader: Job? = null
    private var art: ByteArray? = null
    private var timed: Pair<LyricsTimeline,Long>? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            visible.value = screen.showing
            app.overlay.refresh()
        }
    }

    init {
        // USER_PRESENT 来自独立 UID 的 SystemUI。仅接收系统保护的广播，状态由 KeyguardManager 确认。
        ContextCompat.registerReceiver(app,receiver,IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        },ContextCompat.RECEIVER_EXPORTED)
    }

    fun close() = app.unregisterReceiver(receiver)

    fun publish() {
        val id = engine.current?.key
        if (key != id) {
            key = id
            reader?.cancel()
            art = null
            timed = null
            if (id != null) reader = observe(id)
        }
        val line = timed?.let { (timeline,offset) ->
            timeline.lines.getOrNull(timeline.frame(engine.positionMs,offset).index)?.text?.take(256)
        }
        player.publish(art,line)
    }

    private fun observe(id: String) = scope.launch {
        val file = app.database.metadata().observeFile(id).distinctUntilChanged()
        launch {
            file.flatMapLatest { row ->
                if (row == null) flowOf(null) else app.metadata.observe(row,Field.Cover)
            }.catch { emit(null) }.mapLatest { data ->
                withContext(Dispatchers.Default) { sessionArtwork(id,data) }
            }.catch { emit(null) }.collect { image ->
                art = image
                publish()
            }
        }
        combine(visible,LockScreenLyrics.enabled(app.database.settings())) { locked,enabled -> locked && enabled }
            .distinctUntilChanged().flatMapLatest { show ->
                if (!show) flowOf(null)
                else file.flatMapLatest { row ->
                    if (row == null) flowOf(null)
                    else combine(lyrics.observe(row),lyrics.offset(id)) { timeline,ms ->
                        if (timeline.timed) timeline to ms else null
                    }.catch { emit(null) }
                }
            }.catch { emit(null) }.collect { value ->
                timed = value
                publish()
            }
    }
}
