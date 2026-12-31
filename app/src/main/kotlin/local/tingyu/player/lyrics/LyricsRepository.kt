package local.tingyu.player.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import local.tingyu.player.db.*
import local.tingyu.player.metadata.*

class LyricsRepository(private val db: TingyuDatabase, private val metadata: MetadataRepository) {
    fun observe(file: MediaFileEntity) = metadata.observe(file,Field.Lyrics).map { bytes ->
        LyricsParser.parse(bytes?.let(LyricsImport::decode))
    }.flowOn(Dispatchers.Default)
    fun offset(id: String) = db.metadata().offset(id).map { it ?: 0L }
    suspend fun adjust(id: String, ms: Long) = db.metadata().offset(LyricPreferenceEntity(id,ms.coerceIn(offsetRange)))
}
