package local.tingyu.player.metadata

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FlacReader(private val context: Context) {
    private fun sampleRate(uri: Uri): Long? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.getInteger(MediaFormat.KEY_SAMPLE_RATE)?.toLong()?.takeIf { it > 0 }
        } finally { extractor.release() }
    }.getOrNull()

    fun read(uri: Uri): FileFacts {
        val resolver = context.contentResolver
        resolver.openInputStream(uri)?.buffered()?.use { input ->
            input.mark(4)
            val magic = ByteArray(4)
            if (input.read(magic) == 4 && String(magic) == "fLaC") {
                input.reset()
                return parse(input)
            }
        }
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            fun tag(key: Int) = reader.extractMetadata(key).shortTag()
            val format = when (val mime = tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)) {
                "audio/mpeg" -> "MP3"
                else -> mime?.removePrefix("audio/")?.uppercase()
            }
            return FileFacts("",tag(7),tag(2),tag(1),format,
                if (android.os.Build.VERSION.SDK_INT >= 31) tag(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toLongOrNull() else sampleRate(uri),
                durationMs = tag(9)?.toLongOrNull(), bitrate = tag(20)?.toLongOrNull(), picture = reader.embeddedPicture)
        } finally { reader.release() }
    }

    fun parse(stream: InputStream): FileFacts {
        val input = DataInputStream(stream)
        require(input.readInt() == 0x664c6143)
        val tags = mutableMapOf<String,String>()
        var picture: ByteArray? = null
        var facts: FileFacts? = null
        var budget = 24 * 1024 * 1024
        do {
            val header = input.readInt()
            val size = header and 0xffffff
            budget -= size + 4
            require(budget >= 0)
            val kind = header ushr 24 and 127
            require(facts != null || kind == 0)
            val b = ByteBuffer.wrap(ByteArray(size).also(input::readFully))
            fun bytes(): ByteArray {
                val n = b.int
                require(n in 0..b.remaining())
                return ByteArray(n).also { b.get(it) }
            }
            when (kind) {
                0 -> {
                    require(size == 34 && facts == null)
                    val info = b.getLong(10)
                    val rate = info ushr 44
                    val samples = info and 0xfffffffffL
                    require(rate > 0)
                    facts = FileFacts("", format = "FLAC", sampleRate = rate, bitDepth = (info ushr 36 and 31) + 1,
                        durationMs = if (samples > 0) (samples * 1000 + rate/2) / rate else null)
                }
                4 -> {
                    b.order(ByteOrder.LITTLE_ENDIAN)
                    bytes()
                    val count = b.int
                    require(count in 0..65536)
                    repeat(count) {
                        val tag = String(bytes(),Charsets.UTF_8)
                        val key = tag.substringBefore('=').uppercase()
                        val value = tag.substringAfter('=',"").trim()
                        val limit = when (key) {
                            "LYRICS","UNSYNCEDLYRICS","SYNCEDLYRICS" -> 512000
                            "REPLAYGAIN_TRACK_GAIN","REPLAYGAIN_TRACK_PEAK","TITLE","ARTIST","ALBUM" -> MAX_METADATA_CHARS
                            else -> 0
                        }
                        if (value.length in 1..limit) tags.putIfAbsent(key,value)
                    }
                }
                6 -> {
                    val type = b.int
                    bytes()
                    bytes()
                    b.position(b.position()+16)
                    if (type == 3 || picture == null) picture = bytes().takeIf { it.isNotEmpty() }
                }
            }
        } while (header >= 0)
        return requireNotNull(facts).copy(title = tags["TITLE"], artist = tags["ARTIST"], album = tags["ALBUM"],
            lyrics = tags["SYNCEDLYRICS"] ?: tags["LYRICS"] ?: tags["UNSYNCEDLYRICS"], picture = picture,
            replayGain = tags["REPLAYGAIN_TRACK_GAIN"], replayPeak = tags["REPLAYGAIN_TRACK_PEAK"])
    }
}
