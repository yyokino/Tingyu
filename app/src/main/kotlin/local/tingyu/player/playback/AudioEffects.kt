package local.tingyu.player.playback

import android.media.audiofx.Equalizer
import kotlin.math.pow

data class EffectSupport(
    val enabled: Boolean = false, val message: String = "均衡器已关闭",
    val presets: List<String> = emptyList(), val centers: List<Int> = emptyList(),
    val headroom: Float = 1f, val minDb: Int = -12, val maxDb: Int = 12,
)

class AudioEffects(private val session: Int) {
    private var effect: Equalizer? = null
    val attached get() = effect != null
    fun release() {
        val old = effect
        effect = null
        runCatching { old?.enabled = false }
        runCatching { old?.release() }
    }

    fun apply(settings: AudioSettings): EffectSupport {
        if (!settings.eq || session <= 0) {
            release()
            return if (settings.eq) EffectSupport(message = "等待音频会话") else EffectSupport()
        }
        return try {
            val eq = effect ?: Equalizer(0, session).also { effect = it }
            check(eq.hasControl())
            val presets = List(eq.numberOfPresets.toInt()) { eq.getPresetName(it.toShort()) }
            val centers = List(eq.numberOfBands.toInt()) { eq.getCenterFreq(it.toShort()) / 1000 }
            check(centers.isNotEmpty())
            val range = eq.bandLevelRange
            val min = maxOf(-15, range[0] / 100)
            val max = minOf(15, range[1] / 100)
            val custom = settings.custom || presets.isEmpty()
            if (custom) centers.indices.forEach { i ->
                val db = (settings.bands.getOrNull(i) ?: 0).coerceIn(min,max)
                eq.setBandLevel(i.toShort(), (db * 100).toShort())
            } else eq.usePreset(settings.preset.coerceIn(presets.indices).toShort())
            val boost = centers.indices.maxOf { eq.getBandLevel(it.toShort()).toInt() }.coerceAtLeast(0)
            eq.enabled = true
            check(eq.enabled)
            EffectSupport(true, if (custom) "自定义频段" else "系统预设", presets, centers,
                10.0.pow(-boost / 2000.0).toFloat(), min, max)
        } catch (_: RuntimeException) {
            release()
            EffectSupport(message = "当前输出不支持系统均衡器，已旁路")
        }
    }
}
