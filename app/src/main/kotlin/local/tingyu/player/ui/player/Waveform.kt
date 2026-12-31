@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import local.tingyu.player.db.*
import local.tingyu.player.metadata.*
import local.tingyu.player.ui.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap

@Composable
fun Waveform(peaks: ByteArray, fraction: Float) {
    val active = Blue
    val inactive = Muted.copy(alpha = .38f)
    Canvas(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 10.dp)) {
        val step = size.width / peaks.size
        val max = peaks.max().toFloat().coerceAtLeast(1f)
        peaks.forEachIndexed { index, peak ->
            val x = (index+0.5f)*step
            val y = size.height/2
            val h = (peak/max*y*.92f).coerceAtLeast(1.dp.toPx())
            drawLine(if (x <= fraction*size.width) active else inactive,
                Offset(x,y-h),Offset(x,y+h),step*.63f,StrokeCap.Round)
        }
    }
}
