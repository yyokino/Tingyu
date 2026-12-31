@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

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
import local.tingyu.player.metadata.CloudMode
import local.tingyu.player.playback.*
import local.tingyu.player.ui.*


@Composable
fun ScanSettings(model: HomeViewModel, home: HomeState, grant: () -> Unit) {
    val settings by model.scanner.filter.collectAsStateWithLifecycle(null)
    val filter = settings ?: return
    var only by remember(filter) { mutableStateOf(filter.musicOnly) }
    var formats by remember(filter) { mutableStateOf(filter.excludedFormats) }
    var folders by remember(filter) { mutableStateOf(filter.directories.joinToString("\n")) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("过滤铃声、闹钟和非音乐音频", Modifier.weight(1f))
        Switch(only, { only = it })
    }
    Text("扫描格式", fontWeight = FontWeight.Bold)
    val options = (listOf("flac","mp3","wav","ape","m4a") + formats +
        home.files.values.mapNotNull { it.format?.lowercase() }).distinct()
    for (format in options) {
        Row(Modifier.fillMaxWidth().clickable {
            formats = if (format in formats) formats - format else formats + format
        }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(format !in formats, { formats = if (it) formats - format else formats + format })
            Text(format.uppercase())
        }
    }
    OutlinedTextField(folders, { folders = it }, Modifier.fillMaxWidth(), label = { Text("忽略目录，每行一个") },
        placeholder = { Text("Music/Recordings") }, minLines = 2)
    Spacer(Modifier.height(12.dp))
    Text("清空目录或重新勾选格式后刷新，即可恢复显示。原文件会保留。", color = Muted, fontSize = 14.sp)
    if (home.scan.status == ScanStatus.Denied) TextButton(onClick = grant) { Text("授权访问") }
    Button(onClick = {
        model.refresh(filter = ScanFilter(formats, folders.lines().map { it.trim().trim('/') }
            .filter { it.isNotEmpty() }.toSet(), only))
    }, enabled = home.scan.status !in listOf(ScanStatus.Denied, ScanStatus.Scanning)) { Text("保存并刷新") }
    Text(when (home.scan.status) {
        ScanStatus.Scanning -> "已扫描 ${home.scan.processed} 首"
        ScanStatus.Denied -> "未授权访问音频"
        ScanStatus.Failed -> "扫描失败，请重试"
        ScanStatus.Offline -> "存储离线"
        else -> "可播放 ${home.ready.size} 首"
    }, color = Muted)
    val removed by model.library.removed.collectAsStateWithLifecycle(emptyList())
    var restoring by remember { mutableStateOf(false) }
    if (removed.isNotEmpty()) {
        TextButton(onClick = { restoring = true }) { Text("已移除的歌曲（${removed.size}）") }
        if (restoring) AlertDialog(onDismissRequest = { restoring = false },
            title = { Text("已移除的歌曲") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(removed, key = { it.trackId }) { track ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Line(track.title)
                                Line(track.artist ?: "未知歌手", Muted, true)
                            }
                            TextButton(onClick = {
                                if (removed.size == 1) restoring = false
                                model.setRemoved(track.trackId, false)
                            }) { Text("恢复") }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { restoring = false }) { Text("完成") } })
    }
    val scope = rememberCoroutineScope()
    val online by model.app.matches.enabled.collectAsStateWithLifecycle(false)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("联网查找缺失资料",Modifier.weight(1f))
        Switch(online,{ on -> scope.launch { model.app.matches.toggle(on) } })
    }
    Text("将当前曲目的歌名、歌手或搜索词发给 MusicBrainz，文字候选需手动确认。",
        color = Muted,fontSize = 14.sp)
    CloudAutoSwitch(model)
}

@Composable
internal fun CloudAutoSwitch(model: HomeViewModel) {
    val mode by model.app.cloud.mode.collectAsStateWithLifecycle(null)
    SettingSwitch("自动匹配歌词和封面",mode != null,model::setCloudEnabled)
    if (mode == CloudMode.Legacy) {
        TextButton(onClick = { model.setCloudEnabled(true) }) { Text("启用备用匹配渠道") }
    }
    Text("播放时按歌名和歌手查询，仅补缺，不上传音频。" +
        if (mode == CloudMode.Legacy) "当前仅使用原渠道。" else "缺少歌词或封面时会尝试备用渠道。",
        color = Muted,fontSize = 14.sp)
}
