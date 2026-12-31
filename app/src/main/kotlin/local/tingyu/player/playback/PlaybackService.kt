package local.tingyu.player.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import local.tingyu.player.AppContainer
import local.tingyu.player.MainActivity
import local.tingyu.player.library.AudioAccess
import local.tingyu.player.library.MediaRow
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal val localCommand = SessionCommand("local.tingyu.player.CONTROL", Bundle.EMPTY)
internal const val EXTRA_PAUSED_ENTRY = "pausedEntry"
internal const val EXTRA_PAUSED_POSITION = "pausedPositionMs"

@UnstableApi
class PlaybackService : MediaSessionService() {
    private val main = Handler(Looper.getMainLooper())
    private val app get() = application as AppContainer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var recorder: SessionRecorder
    private var initialized = false
    private var storageError = false
    private var files = emptyMap<String, MediaRow>()
    private lateinit var engine: PlaybackCoordinator
    private lateinit var player: SessionPlayer
    private lateinit var display: SessionDisplay
    private lateinit var session: MediaSession
    private val instanceId = UUID.randomUUID().toString()
    private var publishedQueue: Triple<Long, PlayMode, String?>? = null
    private var publishedSleep: Triple<Long?, Boolean, Long>? = null
    private var pausedPosition: PausedPosition? = null
    private lateinit var focus: AudioFocusPolicy
    private var settings = AudioSettings()
    private val preferences by lazy {
        app.database.settings().observe("audio").map { AudioSettings.decode(it?.valueJson) }.distinctUntilChanged()
    }
    private val levels = mutableMapOf<String, TrackLevel?>()
    private var analysis: Job? = null
    private var analysisKeys = emptyList<String>()

    private fun applyAudio() {
        val keys = if (settings.normalize) listOfNotNull(engine.current?.key,
            engine.queue.getOrNull(engine.index + 1)?.key, channels[0].key, channels[1].key).distinct() else emptyList()
        if (keys != analysisKeys) {
            analysis?.cancel()
            analysisKeys = keys
            levels.keys.retainAll(keys)
            analysis = scope.launch {
                for (key in keys) {
                    if (levels.containsKey(key)) continue
                    val level = try {
                        val file = app.database.metadata().file(key)
                        file?.let { app.waveforms.level(key, it.fileRevision) }
                    } catch (e: Exception) {
                        ensureActive()
                        null
                    }
                    ensureActive()
                    levels[key] = level
                    main.post(tick)
                }
            }
        }
        channels.forEach { it.apply(settings, levels[it.key]) }
        val current = channels.firstOrNull { it.sample().entryId == engine.current?.id }
        app.audioSupport.value = channels.firstOrNull { settings.eq && it.key != null && !it.support.enabled }?.support
            ?: current?.support ?: EffectSupport(message = "播放歌曲后检测系统均衡器")
        val key = engine.current?.key
        app.audioStatus.value = listOfNotNull(engine.fallback, if (settings.normalize && key != null) {
            levels[key]?.let { it.source + " · " + (minOf(1f, it.factor) * 100).toInt() + "%" }
                ?: if (key in levels) "无可用响度数据，保留原电平" else "正在本机分析响度…"
        } else null).joinToString(" · ")
    }

    private val tick = Runnable { dispatch(PlaybackEvent.Tick) }
    private val channels = List(2) {
        ExoChannel(this, { key -> files[key] }) {
            // 不在 ExoPlayer 同步回调里重入协调器，只采集最新装载的状态。
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = PlaybackCoordinator(channels[0], channels[1], SystemClock::elapsedRealtime)
        focus = AudioFocusPolicy(this, ::dispatch)
        player = SessionPlayer(engine, ::dispatch)
        display = SessionDisplay(app,scope,engine,player)
        val openApp = Intent.makeMainActivity(ComponentName(this, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_IMMUTABLE))
            .setSessionExtras(sessionExtras())
            .setCallback(Controls()).build()
        recorder = SessionRecorder(engine, app.snapshots)
        scope.launch {
            try {
                settings = preferences.first()
                engine.configure(settings.overlapMs, settings.gapless)
                val saved = app.snapshots.restore()
                files = app.catalog.first()
                if (saved != null) {
                    engine.restore(saved)
                    recorder.restore(saved)
                    removeExcluded(files)
                }
                initialized = true
                app.overlay.bind { engine.current?.key to engine.positionMs }
                session.setSessionExtras(sessionExtras())
                publish()
                launch {
                    preferences.collect { updated ->
                        if (settings != updated) {
                            settings = updated
                            engine.configure(updated.overlapMs, updated.gapless)
                            publish(force = true)
                        }
                    }
                }
                launch { app.snapshots.failed.collect { storageError = it; publish() } }
                app.catalog.collect { latest ->
                    val old = files
                    files = latest
                    val pruned = removeExcluded(latest)
                    val invalid = engine.queue.any {
                        val before = old[it.key]
                        val after = latest[it.key]
                        // URI 由存储卷和媒体 ID 确定，避免每次刷新都在主线程为整条队列构造 URI。
                        before?.id != after?.id || before?.volume != after?.volume ||
                            before?.generation != after?.generation
                    }
                    if (invalid) {
                        analysis?.cancel()
                        levels.clear()
                        analysisKeys = emptyList()
                        engine.refreshSources()
                    }
                    if (invalid || pruned) publish(force = pruned)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                storageError = true
                session.setSessionExtras(sessionExtras())
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    // 仅清除主动移除的曲目。存储离线、权限变化等仍走原来的不可用处理。
    private suspend fun removeExcluded(latest: Map<String, MediaRow>): Boolean {
        if (engine.queue.all { it.key in latest }) return false
        val removed = app.database.library().removed().first().mapTo(hashSetOf()) { it.trackId }
        if (engine.queue.none { it.key in removed }) return false
        recorder.sample()
        engine.edit(QueueAction.Exclude(removed))
        return true
    }

    private fun dispatch(event: PlaybackEvent) {
        if (!initialized) return
        if (event != PlaybackEvent.Tick) recorder.sample()
        val pausedEntry = if (event is PlaybackEvent.Skip && !engine.wantsPlay) engine.current?.id else null
        if (event != PlaybackEvent.Play || (available() && focus.acquire())) engine.accept(event)
        // 系统媒体控件切换成功后才请求焦点。空队列、定时到期或原地重播都不触发。
        if (pausedEntry != null && engine.current?.id != pausedEntry && available() && focus.acquire()) {
            engine.accept(PlaybackEvent.Play)
        }
        publish(force = event != PlaybackEvent.Tick, seek = event is PlaybackEvent.Seek)
    }

    private data class PausedPosition(val entryId: String, val ms: Long)

    private fun available() = engine.current?.key in files && AudioAccess.granted(this)

    private fun message() = when {
        storageError -> "无法保存或恢复播放进度，请检查存储空间"
        engine.current != null && !available() -> "歌曲不可用，请刷新曲库或重新选歌"
        else -> engine.error
    }

    private fun sessionExtras() = Bundle().apply {
        putString("instance", instanceId)
        putLong("revision", engine.revision)
        putInt("mode", engine.mode.ordinal)
        putBoolean("initialized", initialized)
        putString("error", message())
        engine.deadline?.let { putLong("deadline", it) }
        putBoolean("stopAtEnd", engine.stopsAtEnd)
        putLong("timerCancellation", engine.cancellation)
        pausedPosition?.let {
            putString(EXTRA_PAUSED_ENTRY, it.entryId)
            putLong(EXTRA_PAUSED_POSITION, it.ms)
        }
    }

    // 控制器会先冻结估算进度。通道暂停后仍可能校正位置，此时未必再触发播放状态事件。
    private fun publishPausedPosition() {
        val position = if (engine.wantsPlay) null else engine.current?.let { entry ->
            val sample = engine.sample
            if (sample.entryId == entry.id && !sample.advancing) PausedPosition(entry.id, sample.positionMs)
            else null
        }
        val queue = Triple(engine.revision, engine.mode, message())
        val timer = Triple(engine.deadline, engine.stopsAtEnd, engine.cancellation)
        if (position == pausedPosition && queue == publishedQueue && timer == publishedSleep) return
        publishedSleep = timer
        publishedQueue = queue
        pausedPosition = position
        session.setSessionExtras(sessionExtras())
    }

    private fun publish(force: Boolean = false, seek: Boolean = false) {
        if (initialized) applyAudio()
        if (initialized) recorder.sample(force, seek)
        main.removeCallbacks(tick)
        if (!engine.wantsPlay) focus.abandon()
        display.publish()
        publishPausedPosition()
        if (initialized) app.overlay.refresh()
        app.observer?.invoke(engine, focus.status)
        val remaining = engine.deadline?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0) }
        val interval = when {
            !engine.wantsPlay || engine.blocked -> remaining ?: return
            engine.incoming != null -> 40L
            else -> 250L
        }
        main.postDelayed(tick, minOf(interval, remaining ?: Long.MAX_VALUE))
    }

    private inner class Controls : MediaSession.Callback {
        private fun own(info: MediaSession.ControllerInfo) =
            info.uid == Process.myUid() && info.packageName == packageName

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo):
            MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (own(controller)) builder.setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(localCommand).build()
            )
            return builder.build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                                     customCommand: SessionCommand, args: Bundle) =
            Futures.immediateFuture(SessionResult(when {
                !own(controller) || customCommand != localCommand -> SessionError.ERROR_PERMISSION_DENIED
                applyCommand(args) -> SessionResult.RESULT_SUCCESS
                else -> SessionError.ERROR_BAD_VALUE
            }))
    }

    private fun applyCommand(args: Bundle): Boolean {
        if (!initialized) return false
        recorder.sample()
        when (args.getString("action")) {
            "next", "previous" -> {
                // 应用内切歌保留原有暂停意图。
                engine.accept(PlaybackEvent.Skip(if (args.getString("action") == "next") 1 else -1))
            }
            "search" -> {
                if (!AudioAccess.granted(this)) return false
                val key = args.getString("key") ?: return false
                val hit = files[key]?.toEntry(key) ?: return false
                val next = QueuePolicy.search(engine.state, hit, files.keys) {
                    files.map { (id, row) -> if (id == key) hit else row.toEntry(id) }
                }
                if (!focus.acquire()) return false
                engine.start(next, settings.overlapMs, settings.gapless)
            }
            "play" -> {
                if (!AudioAccess.granted(this)) return false
                val keys = args.getStringArrayList("keys") ?: return false
                val index = args.getInt("index")
                val ms = if (args.getBoolean("preferences")) settings.overlapMs else args.getLong("overlap")
                if (index !in keys.indices || (ms != 0L && ms !in 1000..10_000)) return false
                val rows = keys.map { files[it] ?: return false }
                if (!focus.acquire()) return false
                engine.start(rows.mapIndexed { i, row -> row.toEntry(keys[i]) },
                    index, ms, if (args.getBoolean("preferences")) settings.gapless else args.getBoolean("gapless"),
                    PlayMode.entries.getOrNull(args.getInt("mode", -1)) ?: engine.mode)
            }
            "move", "remove", "mode", "clear", "insert", "select" -> {
                val id = args.getString("id").orEmpty()
                val action = when (args.getString("action")) {
                    "move" -> QueueAction.Move(id, args.getString("target") ?: return false)
                    "remove" -> QueueAction.Remove(id)
                    "select" -> QueueAction.Select(id)
                    "mode" -> QueueAction.Mode(PlayMode.entries.getOrNull(args.getInt("mode")) ?: return false)
                    "insert" -> {
                        val key = args.getString("key") ?: return false
                        val row = files[key] ?: return false
                        QueueAction.Insert(row.toEntry(key))
                    }
                    else -> QueueAction.Clear
                }
                if (args.getLong("revision") != engine.revision &&
                    (action is QueueAction.Insert || action == QueueAction.Clear || action is QueueAction.Mode)) return false
                engine.edit(action)
            }
            "timer" -> {
                val delay = args.getLong("ms")
                if (delay !in 0..86_400_000) return false
                engine.deadline = if (delay == 0L) null else SystemClock.elapsedRealtime() + delay
                engine.stopAtEnd(false)
            }
            "end" -> {
                engine.deadline = null
                engine.stopAtEnd(args.getBoolean("enabled"))
            }
            else -> return false
        }
        publish(force = true)
        return true
    }

    private fun MediaRow.toEntry(id: String) = Entry(UUID.randomUUID().toString(), id, title, durationMs, artist)

    override fun onDestroy() {
        display.close()
        app.overlay.bind(null)
        scope.cancel()
        if (initialized) recorder.sample(force = true)
        main.removeCallbacksAndMessages(null)
        focus.abandon()
        session.release()
        player.release()
        channels.forEach { it.clear() }
        super.onDestroy()
    }
}
