@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.theme

import android.graphics.BitmapFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.*
import androidx.core.graphics.get
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import local.tingyu.player.MainActivity
import local.tingyu.player.db.MediaFileEntity
import local.tingyu.player.metadata.Field
import local.tingyu.player.ui.HomeViewModel

val LocalAppearance = staticCompositionLocalOf { Appearance() }

@Composable
fun TingyuTheme(model: HomeViewModel, file: MediaFileEntity?, content: @Composable () -> Unit) {
    val s by remember(model) {
        model.app.database.settings().observe("appearance").map { Appearance.decode(it?.valueJson) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(Appearance())
    val cover = if (s.accent != 1 || file == null) null else key(file) {
        remember(file) {
            model.app.metadata.observe(file, Field.Cover).map { bytes ->
                bytes?.let {
                    val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(it,0,it.size,opt)
                    opt.inJustDecodeBounds = false
                    opt.inSampleSize = 1
                    while (maxOf(opt.outWidth,opt.outHeight) / opt.inSampleSize > 64) opt.inSampleSize *= 2
                    BitmapFactory.decodeByteArray(it,0,it.size,opt)?.let { image ->
                        val colors = mutableListOf<Int>()
                        for (y in 0 until image.height step 3) for (x in 0 until image.width step 3)
                            colors.add(image[x,y])
                        colors.groupingBy { rgb -> rgb and 0xffe0e0e0.toInt() }.eachCount()
                            .maxByOrNull { entry -> entry.value }?.key
                    }
                }
            }.flowOn(Dispatchers.Default)
        }.collectAsStateWithLifecycle(null).value
    }
    val dark = isSystemInDarkTheme()
    val palette = remember(s,cover,dark) { ColorPolicy.resolve(s,cover,dark) }
    val view = LocalView.current
    LaunchedEffect(view,s.fullscreen,palette.dark) {
        val window = (view.context as? MainActivity)?.window ?: return@LaunchedEffect
        val bars = WindowCompat.getInsetsController(window,view)
        bars.isAppearanceLightNavigationBars = !palette.dark
        bars.isAppearanceLightStatusBars = !palette.dark
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (s.fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars())
        else bars.show(WindowInsetsCompat.Type.systemBars())
    }
    val scheme = remember(palette) {
        val defaults = if (palette.dark) darkColorScheme() else lightColorScheme()
        with(palette) {
            defaults.copy(primary = Color(blue),onPrimary = Color(paper),
                surface = Color(paper),background = Color(paper),onBackground = Color(ink),onSurface = Color(ink),
                surfaceContainerHigh = Color(panel),secondaryContainer = Color(panel),onSecondaryContainer = Color(ink),
                onSurfaceVariant = Color(muted),error = Color(rose))
        }
    }
    CompositionLocalProvider(LocalAppearance provides s) { MaterialTheme(colorScheme = scheme,content = content) }
}
