package local.tingyu.player.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.navigation3.scene.Scene

internal const val PAGE_NAME = "tingyu.page"

internal fun Scene<Page>.opensPlayer() = entries.lastOrNull()?.metadata?.get(PAGE_NAME) == "player"

internal fun pageMotion(motion: Int, back: Boolean, vertical: Boolean = false): ContentTransform {
    if (motion == 0) return EnterTransition.None togetherWith ExitTransition.None
    if (motion == 1) return fadeIn(tween(160)) togetherWith fadeOut(tween(140))

    val duration = when {
        vertical -> if (back) 270 else 320
        back -> 230
        else -> 280
    }
    // 新页覆盖旧页，底层只轻移一小段。返回时让离开的页面始终在上方。
    val enter = if (vertical) {
        slideInVertically(tween(duration)) { if (back) -it / 16 else it }
    } else {
        slideInHorizontally(tween(duration)) { if (back) -it / 5 else it }
    }
    val exit = if (vertical) {
        slideOutVertically(tween(duration)) { if (back) it else -it / 16 }
    } else {
        slideOutHorizontally(tween(duration)) { if (back) it else -it / 5 }
    }
    return if (back) {
        ((enter + fadeIn(tween(duration), initialAlpha = .68f)) togetherWith exit)
            .apply { targetContentZIndex = -1f }
    } else enter togetherWith (exit + fadeOut(tween(duration), targetAlpha = .68f))
}
