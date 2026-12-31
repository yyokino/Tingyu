package local.tingyu.player.metadata

import android.content.Context
import android.media.*
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.db.TingyuDatabase
import java.nio.ByteOrder
import kotlin.math.abs
import local.tingyu.player.playback.*

data class WaveformState(val peaks: ByteArray = byteArrayOf())

class WaveformGenerator(private val context: Context, private val db: TingyuDatabase, private val cache: AssetCache) {
    fun observe(trackId: String, revision: Long): Flow<WaveformState> = flow {
        val file = db.metadata().file(trackId)
        val duration = db.library().track(trackId)?.durationMs
        if (file?.fileRevision != revision || duration == null || duration <= 0) {
            emit(WaveformState())
            return@flow
        }
        val key = AssetKey(CacheKind.Wave,trackId,revision,"pcm","192")
        val epoch = cache.epoch(key.kind)
        val peaks = cache.get(key) ?: decode(file.uri.toUri(),duration).also {
            if (!cache.putIfCurrent(key,epoch,it) { db.metadata().file(trackId)?.fileRevision == revision }) {
                emit(WaveformState())
                return@flow
            }
        }
        emit(WaveformState(peaks))
    }.catch { if (it !is Exception) throw it else emit(WaveformState()) }.flowOn(Dispatchers.IO)

    suspend fun level(id: String, revision: Long): TrackLevel? = withContext(Dispatchers.IO) {
        val file = db.metadata().file(id)?.takeIf { it.fileRevision == revision } ?: return@withContext null
        val tags = file.tags()
        GainPolicy.replay(tags.optString("gain"), tags.optString("peak"))?.let { return@withContext it }
        val key = AssetKey(CacheKind.Wave, id, revision, "rms")
        val epoch = cache.epoch(key.kind)
        cache.get(key)?.takeIf { it.size == 8 }?.let {
            val data = java.nio.ByteBuffer.wrap(it)
            return@withContext TrackLevel(data.float, data.float, "离线 RMS 估算")
        }
        val meter = LevelMeter()
        decode(file.uri.toUri(), db.library().track(id)?.durationMs?.takeIf { it > 0 } ?: return@withContext null, meter)
        val result = meter.result() ?: return@withContext null
        val bytes = java.nio.ByteBuffer.allocate(8).putFloat(result.factor).putFloat(result.peak!!).array()
        if (cache.putIfCurrent(key, epoch, bytes) { db.metadata().file(id)?.fileRevision == revision }) result else null
    }

    private suspend fun decode(uri: Uri, duration: Long, meter: LevelMeter? = null): ByteArray {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context,uri,null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format,null,null,0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                val peaks = ByteArray(192)
                var done = false
                var idle = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val slot = if (done) -1 else codec.dequeueInputBuffer(2000)
                    if (slot >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(slot)!!,0)
                        done = n < 0
                        codec.queueInputBuffer(slot,0,n.coerceAtLeast(0),extractor.sampleTime.coerceAtLeast(0),
                            if (done) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!done) extractor.advance()
                    }
                    val index = codec.dequeueOutputBuffer(info,2000)
                    if (index < 0) {
                        check(++idle < 1000)
                        continue
                    }
                    idle = 0
                    if (info.size > 0) {
                        val output = codec.getOutputFormat(index)
                        require(output.getInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT) ==
                            AudioFormat.ENCODING_PCM_16BIT)
                        val pcm = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val bin = (info.presentationTimeUs * peaks.size / (duration*1000)).toInt().coerceIn(peaks.indices)
                        var peak = 0
                        while (pcm.hasRemaining()) {
                            val amplitude = abs(pcm.get().toInt())
                            meter?.add(amplitude)
                            peak = maxOf(peak,amplitude)
                        }
                        peaks[bin] = maxOf(peaks[bin].toInt(),(peak shr 8).coerceAtMost(127)).toByte()
                    }
                    codec.releaseOutputBuffer(index,false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                return peaks
            } finally { codec.release() }
        } finally { extractor.release() }
    }
}
