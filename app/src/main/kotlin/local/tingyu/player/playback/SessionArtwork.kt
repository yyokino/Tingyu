package local.tingyu.player.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import local.tingyu.player.ui.drawLandscape

private const val SIDE = 512

// 原始封面可能是数 MB 的内嵌图片。系统会话只接收当前曲的缩略图。
private fun thumbnail(bytes: ByteArray): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
    val side = maxOf(options.outWidth,options.outHeight)
    if (side <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (side / options.inSampleSize >= SIDE * 2) options.inSampleSize *= 2
    val image = BitmapFactory.decodeByteArray(bytes,0,bytes.size,options) ?: return null
    val longest = maxOf(image.width,image.height)
    if (longest <= SIDE) return image
    return try {
        image.scale(maxOf(1,image.width * SIDE / longest),maxOf(1,image.height * SIDE / longest))
    } finally { image.recycle() }
}

internal fun sessionArtwork(key: String, bytes: ByteArray?): ByteArray? {
    val cover = bytes?.let(::thumbnail) ?: createBitmap(SIDE,SIDE).apply {
        CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(asImageBitmap()),
            Size(SIDE.toFloat(),SIDE.toFloat())) { drawLandscape(key.hashCode()) }
    }
    return try {
        val out = ByteArrayOutputStream()
        if (!cover.compress(Bitmap.CompressFormat.JPEG,85,out)) null else out.toByteArray()
    } finally { cover.recycle() }
}
