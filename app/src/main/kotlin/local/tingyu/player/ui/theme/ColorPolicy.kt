package local.tingyu.player.ui.theme

import kotlin.math.pow
import com.google.gson.Gson

data class Appearance(
    val mode: Int = 0, val accent: Int = 0, val custom: Int = 0xff733290.toInt(),
    val blur: Boolean = false, val motion: Int = 2, val fullscreen: Boolean = false,
) {
    fun encode(): String = Gson().toJson(this)
    companion object {
        fun decode(raw: String?): Appearance = runCatching {
            val s = Gson().fromJson(raw, Appearance::class.java)
            require(s.mode in 0..2 && s.accent in 0..2 && s.motion in 0..2)
            s.copy(custom = s.custom or 0xff000000.toInt())
        }.getOrNull() ?: Appearance()
    }
}

data class ThemeColors(val dark: Boolean, val paper: Int, val panel: Int, val ink: Int,
                       val muted: Int, val blue: Int, val rose: Int)

object ColorPolicy {
    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val s = (color shr shift and 255) / 255.0
            return if (s <= .04045) s / 12.92 else ((s + .055) / 1.055).pow(2.4)
        }
        return channel(16) * .2126 + channel(8) * .7152 + channel(0) * .0722
    }
    fun contrast(a: Int,b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x,y) + .05) / (minOf(x,y) + .05)
    }
    fun resolve(preferences: Appearance, coverColor: Int?, systemDark: Boolean): ThemeColors {
        val dark = preferences.mode == 1 || preferences.mode == 2 && systemDark
        fun pick(day: Long, night: Long) = (if (dark) night else day).toInt()
        val paper = pick(0xfffafcff,0xff101b2b)
        val panel = pick(0xffeaf1fc,0xff1e3149)
        val accent = when (preferences.accent) {
            1 -> coverColor
            2 -> preferences.custom
            else -> null
        }?.takeIf { (it ushr 24) == 255 && contrast(it,paper) >= 4.5 && contrast(it,panel) >= 4.5 }
            ?: pick(0xff105ac3,0xff91c8ff)
        return ThemeColors(dark,paper,panel,pick(0xff101e32,0xfff2f6ff),pick(0xff50657d,0xffbbcce1),
            accent,pick(0xffc52853,0xffff90ac))
    }
}
