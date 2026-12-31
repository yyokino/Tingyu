package local.tingyu.player.ui.player

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import local.tingyu.player.db.MediaFileEntity
import local.tingyu.player.db.TrackEntity
import local.tingyu.player.lyrics.LyricsParser
import local.tingyu.player.lyrics.exceeds
import local.tingyu.player.metadata.*
import local.tingyu.player.ui.*

@Composable
internal fun CloudDialog(
    cloud: CloudMatch, file: MediaFileEntity, track: TrackEntity?, linkId: String?,
    dismiss: () -> Unit, saved: (Set<Field>) -> Unit,
) {
    val identity = track?.identity()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var input by remember { mutableStateOf(linkId ?: identity?.keywords().orEmpty()) }
    var results by remember { mutableStateOf(emptyList<CloudSong>()) }
    var preview by remember { mutableStateOf<CloudDraft?>(null) }
    var fields by remember { mutableStateOf(emptySet<Field>()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val draft = preview
    fun runQuery(block: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        busy = true
        message = ""
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) { throw e }
            catch (_: IllegalArgumentException) { message = "请填写歌名、单曲链接或数字 ID" }
            catch (_: Exception) { message = "暂时无法获取资料，请检查网络后重试" }
            finally { busy = false }
        }
    }
    suspend fun load(song: CloudSong) {
        val data = cloud.preview(file,song)
        if (data.assets.isEmpty()) {
            message = when {
                data.failed.isNotEmpty() -> "资料加载失败，请重试或更换版本"
                else -> "该版本没有可用歌词或封面"
            }
            return
        }
        preview = data
        fields = data.assets.keys.filter { file.source(it) == "未知" }.toSet()
    }
    fun search() = runQuery {
        results = emptyList()
        val matches = cloud.lookup(input)
        results = matches.sortedByDescending { identity?.exact(it) == true }
        val best = identity?.automatic(matches) ?: matches.singleOrNull()
        if (best != null) load(best)
        else if (matches.isEmpty()) message = "未找到歌曲，试试单曲链接或更短的歌名"
    }
    LaunchedEffect(linkId) { if (linkId != null) search() }
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(if (draft == null) "歌词匹配" else "确认歌曲版本") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(listOfNotNull(track?.title,track?.artist,time(track?.durationMs)).joinToString(" · "),color = Muted)
                if (draft == null) {
                    OutlinedTextField(input,{ input = it; results = emptyList(); message = "" },
                        Modifier.fillMaxWidth(),enabled = !busy,label = { Text("歌名、单曲链接或 ID") },maxLines = 3)
                    Text("按歌名从多个渠道查询，单曲链接仅提取歌曲 ID。不上传音频。",color = Muted,fontSize = 13.sp)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (message.isNotEmpty()) Text(message,color = MaterialTheme.colorScheme.error)
                    for (song in results) {
                        HorizontalDivider()
                        Column(Modifier.fillMaxWidth().clickable(enabled = !busy) { runQuery { load(song) } }
                            .padding(vertical = 8.dp)) {
                            Text(song.title,color = Blue,fontWeight = FontWeight.SemiBold)
                            Text("${song.artist} · ${time(song.duration)}")
                            Text(listOf(song.album,song.channel.label).filter { it.isNotBlank() }.joinToString(" · "),
                                color = Muted,fontSize = 13.sp)
                        }
                    }
                } else {
                    val song = draft.song
                    if (results.size > 1) TextButton({ preview = null; message = "" },enabled = !saving) { Text("查看其他版本") }
                    if (identity?.exact(song) != true) Text("歌名、歌手、版本或时长不完全一致，请核对。",color = MaterialTheme.colorScheme.error)
                    val cover = draft.assets[Field.Cover]
                    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,cover) {
                        if (cover != null) value = withContext(Dispatchers.Default) {
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(cover,0,cover.size,options)
                            options.inJustDecodeBounds = false
                            options.inSampleSize = 1
                            while (maxOf(options.outHeight,options.outWidth)/options.inSampleSize > 512) options.inSampleSize *= 2
                            BitmapFactory.decodeByteArray(cover,0,cover.size,options)?.asImageBitmap()
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        image?.let { Image(it,"专辑封面",Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))) }
                        Column(Modifier.weight(1f)) {
                            Text(song.title,fontWeight = FontWeight.Bold,color = Blue)
                            Text("${song.artist} · ${time(song.duration)}")
                            Text(listOf(song.album,song.channel.label).filter { it.isNotBlank() }.joinToString(" · "),
                                color = Muted,fontSize = 13.sp)
                        }
                    }
                    val lyrics = remember(draft) { LyricsParser.parse(draft.assets[Field.Lyrics]?.decodeToString()) }
                    if (lyrics.lines.isNotEmpty()) {
                        Text((if (lyrics.timed) "同步歌词" else "纯文本") + " · ${lyrics.lines.size} 行")
                        lyrics.lines.take(4).forEach { Text(it.text,maxLines = 2,color = Muted,fontSize = 14.sp) }
                        if (lyrics.exceeds(track?.durationMs)) Text("末句超出本曲时长",color = MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider()
                    for (field in listOf(Field.Lyrics,Field.Cover)) {
                        val available = field in draft.assets
                        val selected = field in fields
                        val hint = when {
                            field in draft.failed -> "加载失败"
                            !available -> "此版本暂无"
                            file.source(field) == "未知" -> "补全"
                            else -> "替换" + file.source(field)
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(selected,enabled = available && !saving,role = Role.Checkbox) {
                                fields = if (it) fields + field else fields - field
                            }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(selected,null,enabled = available)
                            Text("${field.label} · $hint",Modifier.padding(start = 10.dp))
                        }
                    }
                    if (message.isNotEmpty()) Text(message,color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (draft == null) Button(onClick = ::search, enabled = !busy && input.isNotBlank()) {
                Text(if (busy) "查询中…" else "查询")
            } else Button(enabled = fields.isNotEmpty() && !saving,onClick = {
                saving = true
                scope.launch {
                    try {
                        val applied = cloud.apply(draft,fields)
                        if (applied == fields) saved(applied)
                        else message = "资料已变更，请重新查询后确认"
                    } catch (_: Exception) { ensureActive(); message = "保存失败，请检查存储空间" }
                    finally { saving = false }
                }
            }) { Text(if (saving) "正在保存…" else "应用到本曲") }
        },
        dismissButton = {
            if (draft != null) TextButton(enabled = !saving,onClick = { preview = null; message = "" }) { Text("重新搜索") }
            else TextButton(onClick = dismiss) { Text("取消") }
        })
}
