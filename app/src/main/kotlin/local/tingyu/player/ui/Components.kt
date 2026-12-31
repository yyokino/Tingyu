@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui

import androidx.core.net.toUri
import local.tingyu.player.AppContainer
import local.tingyu.player.metadata.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import local.tingyu.player.db.*
import local.tingyu.player.library.*
import local.tingyu.player.playback.*

import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val Blue: Color @Composable get() = MaterialTheme.colorScheme.primary
val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Paper: Color @Composable get() = MaterialTheme.colorScheme.surface
val Rose: Color @Composable get() = MaterialTheme.colorScheme.error

// 沿用首页原型的 24 × 24 矢量路径。
enum class Glyph(val path: String) {
    Locate("M12 2v3m0 14v3M2 12h3m14 0h3M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0"),
    Comments("M6 4h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3h-7l-5 3v-3a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3Zm2 5h8m-8 4h5"),
    Refresh("M20 10a8 8 0 1 0-1 6M20 5v5h-5"),
    Plus("M12 4v16M4 12h16"),
    Back("M20 12H4m7-7-7 7 7 7"),
    Down("M5 9l7 7 7-7"),
    Right("M9 5l7 7-7 7"),
    Close("M5 5l14 14M5 19L19 5"),
    Heart("M20.7 5.8C18 3 14.1 3.6 12 6.6 9.9 3.6 6 3 3.3 5.8.3 9 2.1 13.1 5.2 16l6.8 5.2 6.8-5.2c3.1-2.9 4.9-7 1.9-10.2Z"),
    Library("M3 4v16M8 4v16m5-15 2-.5 5 15-2 .5Z"),
    Queue("M3 5h18M3 11h10M3 17h7m6-5 6 4-6 4Z"),
    Repeat("M17 2l4 4-4 4M21 6H7q-4 0-4 4v2m4 10-4-4 4-4m-4 4h14q4 0 4-4v-2"),
    Order("M3 6h17M3 12h17M3 18h17m-4-4 4 4-4 4"),
    One("M17 2l4 4-4 3M21 6H7q-4 0-4 4v2m4 10-4-4 4-3m-4 3h14q4 0 4-4v-2m-11-1 2-1.5v5"),
    Shuffle("M3 6h2c6 0 7 12 13 12h3m-3-3 3 3-3 3M3 18h2q2 0 4-3m5-6q2-3 4-3h3m-3-3 3 3-3 3"),
    Dots("M5 12h.1M12 12h.1M19 12h.1"),
    Search("M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 6 6"),
    Play("M6.4 4.3Q6.4 2 8.6 3.3l12 7.3q2 1.4 0 2.8l-12 7.3q-2.2 1.3-2.2-1z"),
    Pause("M5 5q0-1 1-1h3q1 0 1 1v14q0 1-1 1H6q-1 0-1-1ZM14 5q0-1 1-1h3q1 0 1 1v14q0 1-1 1h-3q-1 0-1-1Z"),
    Next("M4 5q0-2 2-1l11 7q1.5 1 0 2L6 20q-2 1-2-1ZM18 4h2.6v16H18Z"),
    Prev("M20 5q0-2-2-1L7 11q-1.5 1 0 2l11 7q2 1 2-1ZM6 4H3.4v16H6Z"),
    Settings("M3 6h4m4 0h10M3 12h10m4 0h4M3 18h4m4 0h10 M7 4h4v4H7z M13 10h4v4h-4z M7 16h4v4H7z"),
    Drag("M4 8h16M4 12h16M4 16h16"),
    Like("M20.7 5.8C18 3 14.1 3.6 12 6.6 9.9 3.6 6 3 3.3 5.8.3 9 2.1 13.1 5.2 16l6.8 5.2 6.8-5.2c3.1-2.9 4.9-7 1.9-10.2Z"),
}

@Composable
fun Symbol(icon: Glyph, color: Color = Ink, side: Dp = 24.dp) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(Modifier.size(side)) {
        scale(size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            val fill = icon in listOf(Glyph.Like, Glyph.Play, Glyph.Pause, Glyph.Next, Glyph.Prev)
            drawPath(path, color, style = if (fill) Fill else Stroke(if (icon == Glyph.Dots) 3.4f else 1.8f,
                cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Action(icon: Glyph, label: String, color: Color = Ink, enabled: Boolean = true, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Symbol(icon, if (enabled) color else color.copy(alpha = .35f))
    }
}

@Composable
fun Top(title: String, back: () -> Unit, titleInset: Dp = 54.dp, end: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 8.dp)) {
        Box(Modifier.align(Alignment.CenterStart)) { Action(Glyph.Back, "返回", click = back) }
        Text(title, Modifier.padding(horizontal = titleInset).align(Alignment.Center),
            fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.align(Alignment.CenterEnd)) { end() }
    }
}

@Composable
fun Cover(file: MediaFileEntity?, modifier: Modifier, large: Boolean = false) {
    val app = LocalContext.current.applicationContext as AppContainer
    val side = if (large) 900 else 240
    key(file, side) {
        val image = if (file == null) null else remember(file,side) {
            app.metadata.observe(file,Field.Cover).map { bytes ->
                bytes?.let {
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(it,0,it.size,options)
                    options.inJustDecodeBounds = false
                    options.inSampleSize = 1
                    while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize > side*2)
                        options.inSampleSize *= 2
                    android.graphics.BitmapFactory.decodeByteArray(it,0,it.size,options)?.asImageBitmap()
                }
            }.flowOn(Dispatchers.IO)
        }.collectAsStateWithLifecycle(null).value
        Box(modifier, contentAlignment = Alignment.Center) {
            val art = image
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Landscape(file?.trackId?.hashCode() ?: 0)
        }
    }
}

@Composable
private fun Landscape(seed: Int) {
    Canvas(Modifier.fillMaxSize()) { drawLandscape(seed) }
}

internal fun DrawScope.drawLandscape(seed: Int) {
    val palette = when (seed and 3) {
        0 -> listOf(0xFF69B2ED, 0xFFE2F7FF, 0xFF5A95CA, 0xFF214673)
        1 -> listOf(0xFFA577A3, 0xFFFFB388, 0xFF974B5E, 0xFF3E304E)
        2 -> listOf(0xFF62B5BB, 0xFFE2F6E8, 0xFF408389, 0xFF173E4C)
        else -> listOf(0xFF416497, 0xFFB9C9EF, 0xFF46588B, 0xFF1E3055)
    }.map { Color(it) }
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(palette.take(2)))
    drawCircle(Color(0xFFFFE9A8), size.minDimension * .105f, androidx.compose.ui.geometry.Offset(w*.64f,h*.39f))
    fun hill(y: Float, dy: Float, color: Color) = drawPath(Path().apply {
        moveTo(0f,h*y)
        cubicTo(.28f*w,(y+dy)*h,.56f*w,(y-dy)*h,w,(y+dy)*h)
        lineTo(w,h); lineTo(0f,h); close()
    }, color)
    hill(.53f,.22f,palette[2])
    hill(.86f,-.36f,palette[3])
}

fun time(ms: Long?): String = if (ms == null) "—:—" else
    "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2,'0')}"

@Composable
fun Line(text: String, color: Color = Ink, small: Boolean = false) {
    Text(text, color = color, fontSize = if (small) 13.sp else 16.sp,
        fontWeight = if (small) FontWeight.Normal else FontWeight.SemiBold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Favorite(enabled: Boolean, click: () -> Unit) {
    Action(if (enabled) Glyph.Like else Glyph.Heart, if (enabled) "取消收藏" else "收藏",
        if (enabled) Rose else Ink, click = click)
}
