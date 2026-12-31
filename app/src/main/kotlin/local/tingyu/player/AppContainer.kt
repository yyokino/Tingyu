package local.tingyu.player

import android.app.Application
import androidx.room.Room
import local.tingyu.player.comments.CommentCache
import local.tingyu.player.comments.CommentRepository
import local.tingyu.player.db.TingyuDatabase
import local.tingyu.player.library.*
import local.tingyu.player.metadata.*
import local.tingyu.player.playback.SnapshotWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import local.tingyu.player.playback.PlaybackCoordinator

class AppContainer : Application() {
    val overlay by lazy { local.tingyu.player.lyrics.OverlayController(this) }
    val audioSupport = kotlinx.coroutines.flow.MutableStateFlow(local.tingyu.player.playback.EffectSupport())
    val audioStatus = kotlinx.coroutines.flow.MutableStateFlow("")
    val assets by lazy { AssetCache(this,database) }
    internal val comments by lazy { CommentRepository(database,CommentCache(cacheDir.resolve("comments"))) }
    val matches by lazy { MatchScheduler(this,database) }
    val matchRunner by lazy { MatchRunner(database,MusicBrainz) }
    val cloud by lazy { CloudMatch(database,assets) }
    val metadata by lazy { MetadataRepository(this,database,assets) }
    val choices by lazy { ChoiceRepository(database,metadata) }
    val waveforms by lazy { WaveformGenerator(this,database,assets) }
    val backups by lazy { local.tingyu.player.backup.BackupRepository(this,database) }
    val scanner by lazy { ScanRepository(database, MediaStoreReader(this)) {
        metadata.refresh(it)
        local.tingyu.player.backup.Relinker(database).reconcile()
    } }
    val snapshots by lazy { SnapshotWriter(database) }
    val catalog by lazy {
        database.library().playable().map { rows ->
            rows.associate { row ->
                val t = row.track
                t.trackId to MediaRow(row.volume, row.mediaId, t.title, row.filename, t.durationMs,
                    t.artist, t.album, t.albumArtist, generation = row.generation, trackId = t.trackId)
            }
        }.flowOn(Dispatchers.Default).buffer(0)
    }
    var observer: ((PlaybackCoordinator, String) -> Unit)? = null

    val database: TingyuDatabase by lazy {
        Room.databaseBuilder(this, TingyuDatabase::class.java, "tingyu.db").build()
    }
}
