package local.tingyu.player.playback

import kotlin.math.pow
import kotlin.math.sqrt
import com.google.gson.Gson

data class AudioSettings(
    val gapless: Boolean = true, val seconds: Int = 0, val normalize: Boolean = false,
    val eq: Boolean = false, val preset: Int = 0, val custom: Boolean = false,
    val bands: List<Int> = emptyList(),
) {
    val overlapMs get() = seconds * 1000L
    fun portable() = AudioSettings(gapless,seconds,normalize)
    fun encode(): String = Gson().toJson(this)
    companion object {
        fun decode(json: String?) = runCatching {
            val s = Gson().fromJson(json, AudioSettings::class.java)
            require(s.seconds in 0..10 && s.preset >= 0 && s.bands.size <= 64 && s.bands.all { it in -15..15 })
            s
        }.getOrNull() ?: AudioSettings()
    }
}

data class TrackLevel(val factor: Float, val peak: Float?, val source: String)

object GainPolicy {
    fun gain(fade: Float, user: Float, trackGain: Float, peak: Float?): Float {
        val limit = 1f / maxOf(1f, peak ?: 1f)
        return fade.coerceIn(0f, 1f) * (user * trackGain).coerceIn(0f, limit)
    }

    fun replay(db: String?, peak: String?): TrackLevel? {
        val value = db?.lowercase()?.removeSuffix("db")?.trim()?.toDoubleOrNull()
            ?.takeIf { it in -60.0..30.0 } ?: return null
        return TrackLevel(10.0.pow(value / 20).toFloat(),
            peak?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0 }, "ReplayGain")
    }
}

/** 缺标签时，以整曲均方根估算相对电平。只衰减，避免提高噪底或削波。 */
class LevelMeter {
    private var count = 0L
    private var sum = 0.0
    private var peak = 0
    fun add(amplitude: Int) {
        peak = maxOf(peak, amplitude)
        count++
        sum += amplitude.toDouble() * amplitude
    }
    fun result(): TrackLevel? {
        if (peak == 0) return null
        val rms = sqrt(sum / count) / 32768.0
        return TrackLevel((0.1 / rms).coerceAtMost(1.0).toFloat(), peak / 32768f, "离线 RMS 估算")
    }
}
