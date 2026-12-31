package local.tingyu.player.library

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import local.tingyu.player.metadata.shortTag

data class MediaRow(
    val volume: String, val id: Long, val title: String, val filename: String,
    val durationMs: Long?, val artist: String?,
    val album: String? = null, val albumArtist: String? = null, val directory: String? = null,
    val bytes: Long = 0, val generation: Long = 0, val music: Boolean = true,
    val fingerprint: String? = null, val trackId: String? = null,
) {
    val format get() = filename.substringAfterLast('.', "").uppercase()
    val key get() = trackId ?: "$volume:$id"
    val uri get() = ContentUris.withAppendedId(Media.getContentUri(volume), id)
}

interface ScanSource {
    fun granted(): Boolean
    fun volumes(): Set<String>
    fun generation(volume: String): Long
    fun version(volume: String): String
    fun batches(volume: String, after: Long?, through: Long): Flow<List<MediaRow>>
}

class MediaStoreReader(private val context: Context) : ScanSource {
    override fun granted() = AudioAccess.granted(context)
    override fun volumes() = MediaStore.getExternalVolumeNames(context)
    override fun version(volume: String) = checkNotNull(MediaStore.getVersion(context, volume))
    override fun generation(volume: String) = MediaStore.getGeneration(context, volume)
    override fun batches(volume: String, after: Long?, through: Long): Flow<List<MediaRow>> = flow {
        require(volume in MediaStore.getExternalVolumeNames(context))
        val fields = arrayOf(Media._ID, Media.TITLE, Media.DISPLAY_NAME, Media.DURATION, Media.ARTIST,
            Media.ALBUM, Media.ALBUM_ARTIST, Media.RELATIVE_PATH, Media.SIZE, Media.GENERATION_MODIFIED,
            Media.IS_MUSIC, Media.IS_RINGTONE, Media.IS_ALARM, Media.IS_NOTIFICATION)
        val cursor = context.contentResolver.query(
            Media.getContentUri(volume), fields,
            "${Media.GENERATION_MODIFIED} > ? AND ${Media.GENERATION_MODIFIED} <= ?",
            arrayOf((after ?: -1).toString(), through.toString()), Media._ID + " ASC",
        ) ?: error("媒体库暂不可用")
        cursor.use {
            val batch = mutableListOf<MediaRow>()
            while (it.moveToNext()) {
                val name = it.getString(2).orEmpty()
                fun value(i: Int) = it.getString(i)?.takeUnless { s -> s.isBlank() || s == "<unknown>" }
                val row = MediaRow(volume, it.getLong(0), it.getString(1).shortTag().orEmpty().ifBlank { name },
                    name, it.getLong(3).takeIf { ms -> ms > 0 }, value(4).shortTag(), value(5).shortTag(), value(6).shortTag(),
                    value(7), it.getLong(8), it.getLong(9),
                    it.getInt(10) != 0 && (11..13).none { i -> it.getInt(i) != 0 })
                batch += row.copy(fingerprint = TrackIdentity.read(context, row.uri))
                if (batch.size == 32) {
                    emit(batch.toList())
                    batch.clear()
                }
            }
            if (batch.isNotEmpty()) emit(batch.toList())
        }
    }.flowOn(Dispatchers.IO)
}
