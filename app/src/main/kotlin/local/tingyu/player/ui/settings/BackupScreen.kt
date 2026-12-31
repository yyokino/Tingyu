@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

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

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import kotlinx.coroutines.*
import local.tingyu.player.backup.*

@Composable
fun BackupScreen(model: HomeViewModel) {
    val repo = model.app.backups
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var useSettings by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var running by remember { mutableStateOf<Job?>(null) }
    fun start(status: String, block: suspend () -> Unit) {
        running = scope.launch {
            message = status
            try { block() }
            catch (e: CancellationException) {
                message = "已取消"
                throw e
            } catch (e: Exception) {
                message = when {
                    e.message?.contains("32 MiB") == true -> "备份超过 32 MiB，操作未完成"
                    e.message?.contains("10 万") == true -> "历史超过 10 万条，操作未完成"
                    e.message == "历史事件 ID 冲突" -> "历史记录冲突，已停止恢复"
                    e is java.io.IOException || e is SecurityException -> "文件无法读写，请检查授权和可用空间"
                    else -> "操作失败，请检查备份版本、内容及条目上限"
                }
            } finally { running = null }
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { target: Uri? ->
        if (target != null) start("正在导出…") {
            val result = repo.export(target)
            repo.preview(target)
            message = "已导出并回读 · ${result.tracks} 首，${result.events} 条历史，${result.noDigest} 首暂无摘要"
        }
    }
    val load = rememberLauncherForActivityResult(OpenDocument()) { source: Uri? ->
        if (source != null) start("正在检查备份…") {
            preview = repo.preview(source)
            message = ""
            useSettings = false
        }
    }
    HorizontalDivider()
    Text("备份与恢复",fontSize = 22.sp,fontWeight = FontWeight.Bold)
    Text("JSON 含私人听歌历史、收藏、歌单、播放、外观和歌词显示设置，请保存在可信位置。上限 32 MiB、10 万条历史。",color = Muted)
    Text("不含音乐、缓存、授权、手选、歌词偏移和本机扫描目录。恢复后保持当前播放状态。",color = Muted)
    FlowRow(Modifier.fillMaxWidth()) {
        Button(enabled = running == null,onClick = { save.launch("听屿-${System.currentTimeMillis()}.json") }) { Text("导出备份") }
        TextButton(enabled = running == null,onClick = { load.launch(arrayOf("application/json","text/*","application/octet-stream")) }) {
            Text("选择备份并预览")
        }
        if (running != null) TextButton(onClick = { running?.cancel() }) { Text("取消") }
    }
    if (message.isNotBlank()) Text(message,color = Blue)
    preview?.let { p ->
        AlertDialog(onDismissRequest = { if (running == null) preview = null },title = { Text("恢复预览") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("已关联 ${p.linked} 首 · 未关联 ${p.unlinked} 首")
                    Text("收藏 ${p.data.favorites.size} 首 · 歌单 ${p.data.playlists.size} 个 · 历史 ${p.data.events.size} 条")
                    Text("重复历史 ${p.duplicates} 条，将合并。冲突歌单 ${p.conflicts} 个，将另存副本。")
                    if (p.unlinked > 0) Text("未关联记录会保留，重扫后仅自动关联摘要唯一的歌曲。")
                    Text("目录、授权、桌面歌词、系统均衡器、手选和单曲偏移留在本机。")
                    if (p.differences.isNotEmpty()) {
                        val labels = mapOf("audio" to "播放", "appearance" to "外观", "lyrics" to "歌词显示")
                        Text(p.differences.joinToString("、") { labels.getValue(it) } + "设置有差异，默认保留本机自定义值。")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(useSettings,{ useSettings = it },enabled = running == null)
                            Text("使用备份设置")
                        }
                    }
                    if (message.isNotBlank()) Text(message,color = Blue)
                }
            },confirmButton = {
                Button(enabled = running == null,onClick = {
                    start("正在合并…") {
                        val result = RestoreMerger(model.app.database).apply(p,useSettings) { percent ->
                            withContext(Dispatchers.Main) { message = "正在合并 · $percent%" }
                        }
                        message = if (result == RestoreResult.Done) "已合并备份" else "资料已变更，请重新选择备份预览"
                        preview = null
                    }
                }) { Text("确认合并") }
            },dismissButton = {
                TextButton(onClick = { running?.cancel(); preview = null }) { Text("取消") }
            })
    }
}
