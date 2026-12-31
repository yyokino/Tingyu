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
import local.tingyu.player.ui.player.clearCommentImages

@Composable
fun CacheSettings(model: HomeViewModel) {
    Text("数据与缓存",fontSize = 22.sp,fontWeight = FontWeight.Bold)
    val assets = model.app.assets
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<CacheKind?>(null) }
    var error by remember { mutableStateOf(false) }
    for ((kind,label) in listOf(CacheKind.Cover to "封面",CacheKind.Lyrics to "歌词")) {
        val bytes by remember(kind) { assets.size(kind) }.collectAsStateWithLifecycle(0L)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label · ${android.text.format.Formatter.formatFileSize(model.app,bytes)}",Modifier.weight(1f))
            TextButton(onClick = { confirm = kind },enabled = bytes > 0) { Text("清理$label") }
        }
    }
    val comments = model.app.comments.cache
    var commentBytes by remember { mutableLongStateOf(0L) }
    var confirmComments by remember { mutableStateOf(false) }
    LaunchedEffect(comments) { commentBytes = comments.size() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("评论 · ${android.text.format.Formatter.formatFileSize(model.app,commentBytes)}",Modifier.weight(1f))
        TextButton(onClick = { confirmComments = true },enabled = commentBytes > 0) { Text("清理评论") }
    }
    if (confirmComments) AlertDialog(onDismissRequest = { confirmComments = false },
        title = { Text("清理评论缓存？") },
        text = { Text("清理后需联网重新获取评论。已选择的歌曲版本和 B 站视频会保留。") },
        confirmButton = { TextButton(onClick = {
            confirmComments = false
            scope.launch {
                error = runCatching { comments.clear(); clearCommentImages() }.isFailure
                commentBytes = comments.size()
            }
        }) { Text("清理") } },
        dismissButton = { TextButton(onClick = { confirmComments = false }) { Text("取消") } })
    if (error) Text("清理未完成，请稍后重试")
    confirm?.let { kind ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (kind == CacheKind.Lyrics) "清理歌词缓存？" else "清理封面缓存？") },
            text = { Text("本地资料可重新读取，仅有网络缓存的内容离线时将不可用。原文件、手选记录和歌词偏移都会保留。") },
            confirmButton = { TextButton(onClick = {
                confirm = null
                scope.launch { error = runCatching { assets.clear(kind) }.isFailure }
            }) { Text("清理") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } })
    }
}
