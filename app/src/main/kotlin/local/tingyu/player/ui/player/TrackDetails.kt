@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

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
import local.tingyu.player.ui.*
import local.tingyu.player.metadata.*


@Composable
fun TrackDetails(home: HomeState, id: String, open: (Page) -> Unit, back: () -> Unit) {
    val track = home.byId[id]
    val file = home.files[id]
    Column {
        Top("歌曲详情", back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(track?.title ?: "未知", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(track?.artist ?: "未知歌手",color = Muted)
            val fields = listOf("专辑" to track?.album,
                "格式" to file?.format, "时长" to track?.durationMs?.let(::time),
                "采样率" to file?.sampleRate?.let { "$it Hz" }, "位深" to file?.bitDepth?.let { "$it bit" },
                "码率" to file?.bitrate?.let { "$it bps" }, "大小" to file?.bytes?.let { "$it 字节" },
                "文件名" to file?.displayName) + Field.entries.map { it.label+"来源" to file?.source(it) }
            for ((label, value) in fields) Row {
                Text(label, Modifier.width(92.dp), color = Muted)
                Text(value ?: "未知", Modifier.weight(1f))
            }
            if (id in home.copies) Hint("疑似重复文件，已分别保留")
            if (file != null) Button(onClick = { open(Page("match",id)) }) { Text("重新匹配") }
            if (track?.state != "ready") Hint("歌曲暂不可用，请检查音频访问权限和扫描设置。")
        }
    }
}
