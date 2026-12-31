package local.tingyu.player.ui

import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.AppContainer
import local.tingyu.player.db.*
import local.tingyu.player.library.*
import local.tingyu.player.playback.*
import local.tingyu.player.metadata.Field

data class HomeState(
    val tracks: List<TrackEntity> = emptyList(),
    val files: Map<String, MediaFileEntity> = emptyMap(),
    val favorites: List<String> = emptyList(),
    val recent: List<TrackEntity> = emptyList(),
    val lists: List<PlaylistEntity> = emptyList(),
    val members: Map<String,List<String>> = emptyMap(),
    val scan: ScanProgress = ScanProgress(ScanStatus.Scanning),
    val connected: Boolean = false,
    val entryId: String? = null,
    val currentTrackId: String? = null,
    val copies: Set<String> = emptySet(),
) {
    val byId = tracks.associateBy { it.trackId }
    val ready = tracks.filter { it.state == "ready" && scan.status != ScanStatus.Denied }
    val randomEnabled = ready.isNotEmpty() && connected
}

@UnstableApi
class HomeViewModel(application: android.app.Application) : AndroidViewModel(application) {
    val app = application as AppContainer
    val lyrics = local.tingyu.player.lyrics.LyricsRepository(app.database,app.metadata)
    private val jyutping by lazy {
        local.tingyu.player.lyrics.Jyutping(app.resources.assets.open("jyutping.tsv").bufferedReader())
    }

    internal suspend fun readings(timeline: local.tingyu.player.lyrics.LyricsTimeline) =
        withContext(Dispatchers.Default) {
            timeline.lines.map { line ->
                ensureActive()
                jyutping.reading(line.text)
            }
        }

    internal fun setPronunciation(name: String, value: String) {
        viewModelScope.launch { app.database.settings().put(SettingEntity(name, value, false)) }
    }

    val connection = PlaybackConnection(app)
    val library = LibraryRepository(app.database)
    val playlists = PlaylistRepository(app.database)
    val scanner = app.scanner
    private val progress = MutableStateFlow(ScanProgress(ScanStatus.Scanning))
    val cloudStatus = MutableStateFlow<Pair<String,String>?>(null)
    private var job: Job? = null
    private val db = app.database
    // 只有文件记录变化时才重算重复项，切歌、保存进度或修改收藏时复用同一份索引。
    private val indexedFiles = db.library().observeFiles().map { files ->
        val copies = files.groupBy(TrackIdentity::fingerprint)
            .filter { it.key != null && it.value.size > 1 }.values.flatten().map { it.trackId }.toSet()
        files.associateBy { it.trackId } to copies
    }
    private val catalog = combine(db.library().observeAll().distinctUntilChanged(), indexedFiles,
        db.history().recent().distinctUntilChanged(), playlists.favorites) { tracks, index, recent, favorites ->
        val map = tracks.associateBy { it.trackId }
        HomeState(tracks, index.first, favorites, recent.mapNotNull(map::get), copies = index.second)
    }
    val state = combine(catalog, db.playlist().playlists(), db.playlist().items(), progress,
        connection.state.distinctUntilChangedBy { it.connected to it.entryId }
    ) { music, lists, items, scan, session ->
        val visible = items.filter { it.trackId in music.byId }
        val status = when {
            scan.status == ScanStatus.Ready && music.tracks.none { it.state == "ready" } -> ScanStatus.Empty
            scan.status == ScanStatus.Empty && music.ready.isNotEmpty() -> ScanStatus.Ready
            else -> scan.status
        }
        music.copy(lists = lists, members = visible.groupBy({ it.playlistId }, { it.trackId }),
            favorites = music.favorites.filter { it in music.byId }, scan = scan.copy(status = status),
            connected = session.connected, entryId = session.entryId,
            currentTrackId = session.queue.firstOrNull { it.id == session.entryId }?.key)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, HomeState())

    init {
        viewModelScope.launch {
            val playing = connection.state.map { s -> s.queue.find { it.id == s.entryId }?.key }.distinctUntilChanged()
            combine(playing,app.cloud.mode,progress) { id,mode,scan ->
                if (mode != null && scan.status == ScanStatus.Ready) id to mode else null
            }.distinctUntilChanged().collectLatest { request ->
                cloudStatus.value = null
                val id = request?.first ?: return@collectLatest
                delay(450)
                cloudStatus.value = id to "正在匹配歌词…"
                try {
                    val filled = app.cloud.fill(id)
                    cloudStatus.value = if (Field.Lyrics in filled) null else id to "暂无匹配歌词，可手动选择版本"
                } catch (_: Exception) {
                    ensureActive()
                    cloudStatus.value = id to "暂时无法连接，请手动重试"
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val current = connection.state.map { s -> s.queue.find { it.id == s.entryId }?.key }.distinctUntilChanged()
            combine(current,app.matches.enabled,progress) { id,on,scan ->
                if (on && scan.status == ScanStatus.Ready) id else null
            }.distinctUntilChanged().collect { id ->
                if (id != null) app.matches.enqueue(id,Field.entries.toSet())
            }
        }
    }

    fun refresh(manual: Boolean = true, filter: ScanFilter? = null) {
        if (!AudioAccess.granted(app)) {
            job?.cancel()
            progress.value = ScanProgress(ScanStatus.Denied)
            return
        }
        if (!manual && job?.isActive == true) return
        job?.cancel()
        job = viewModelScope.launch(Dispatchers.IO) {
            if (filter != null) scanner.setFilter(filter)
            val reason = if (manual) ScanReason.Refresh else ScanReason.Startup
            scanner.scan(reason).collect { progress.value = it }
        }
    }

    fun setCloudEnabled(value: Boolean) {
        viewModelScope.launch { app.cloud.toggle(value) }
    }

    fun favorite(id: String) {
        val enabled = id !in state.value.favorites
        viewModelScope.launch { playlists.setFavorite(id, enabled) }
    }

    fun setRemoved(id: String, removed: Boolean) {
        viewModelScope.launch {
            try {
                if (removed) library.remove(id) else library.restore(id)
            } catch (_: android.database.SQLException) {
                android.widget.Toast.makeText(app, "曲库更新失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun play(source: List<TrackEntity>, id: String, mode: PlayMode? = null) {
        val keys = source.filter { it.state == "ready" }.map { it.trackId }
        val at = keys.indexOf(id)
        if (at >= 0) connection.play(keys, at, mode)
    }
}
