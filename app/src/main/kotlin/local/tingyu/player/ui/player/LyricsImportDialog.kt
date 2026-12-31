package local.tingyu.player.ui.player

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.tingyu.player.lyrics.*
import local.tingyu.player.metadata.SourceRef
import local.tingyu.player.db.TrackEntity
import local.tingyu.player.ui.*

internal data class LyricDraft(val ref: SourceRef, val timeline: LyricsTimeline)

@Composable
internal fun LyricsWebsite(track: TrackEntity?, report: (String) -> Unit) {
    val context = LocalContext.current
    val words = listOfNotNull(track?.title,track?.artist).joinToString(" ")
    Text("在线查找 · $words", color = Muted)
    TextButton(onClick = {
        try {
            if (words.isNotBlank()) context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("歌曲搜索词", words))
            context.startActivity(Intent(Intent.ACTION_VIEW,"https://mojigeci.com/zh-Hans".toUri()))
        } catch (_: ActivityNotFoundException) { report("没有可用浏览器，请手动打开 mojigeci.com") }
    }) { Text("复制搜索词并打开魔镜歌词网") }
    Text("在网站粘贴搜索词，核对歌手和场次。回到这里选择下载的 LRC 或粘贴歌词。",color = Muted)
}

@Composable
internal fun LyricsImportDialog(
    target: String, duration: Long?, initial: LyricDraft?,
    dismiss: () -> Unit, matchLink: (String) -> Unit, confirm: (SourceRef) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val songId = remember(raw) { LyricsImport.songId(raw) }
    val preview = draft
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (preview == null) "粘贴歌词" else "核对歌词") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(listOfNotNull(target, duration?.let(::time)).joinToString(" · "), color = Blue)
                if (preview == null) {
                    OutlinedTextField(raw, {
                        if (it.length > 128 * 1024) {
                            raw = ""
                            error = "文本过长，请改用本地歌词文件"
                        } else {
                            raw = it
                            error = ""
                        }
                    }, Modifier.fillMaxWidth(), enabled = !busy, minLines = 3, maxLines = 6,
                        label = { Text("LRC 或纯文本") })
                    if (songId != null) {
                        Text("歌曲 $songId · 按歌曲 ID 联网核对版本")
                        Button(onClick = { matchLink(songId) }) { Text("歌词匹配") }
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, "https://music.163.com/song?id=$songId".toUri()))
                            } catch (_: ActivityNotFoundException) { error = "没有可打开歌曲链接的应用" }
                        }) { Text("打开歌曲链接") }
                    } else Text("带时间戳的歌词可同步滚动，纯文本可手动浏览。",color = Muted)
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                } else {
                    val timeline = preview.timeline
                    val lines = timeline.lines
                    val type = if (timeline.timed) "同步歌词 · 末句 ${time(lines.last().ms)}" else "纯文本 · 无时间轴"
                    Text("${lines.size} 行 · $type")
                    if (timeline.exceeds(duration)) Text("末句超出歌曲时长，请核对是否为同一场演出。", color = MaterialTheme.colorScheme.error)
                    lines.take(5).forEach { line ->
                        Text((line.ms?.let { time(it) + "  " } ?: "") + line.text, maxLines = 3)
                        line.translation?.let { Text(it, color = Muted, maxLines = 2) }
                    }
                    if (lines.size > 5) Text("…", color = Muted)
                    Text("仅替换这首歌的歌词选择，不修改音频文件。", color = Muted)
                }
            }
        },
        confirmButton = {
            if (preview != null) Button({ confirm(preview.ref) }) { Text("使用这份歌词") }
            else Button(enabled = !busy && raw.isNotBlank() && songId == null, onClick = {
                busy = true
                scope.launch {
                    val timeline = withContext(Dispatchers.Default) { LyricsImport.preview(raw) }
                    if (timeline == null) error = "请粘贴有效的歌词正文，不能使用链接或网页。"
                    else draft = LyricDraft(SourceRef(raw), timeline)
                    busy = false
                }
            }) { Text(if (busy) "解析中…" else "预览歌词") }
        },
        dismissButton = {
            if (preview != null && initial == null) TextButton({ draft = null }) { Text("继续编辑") }
            else TextButton(dismiss) { Text("取消") }
        })
}
