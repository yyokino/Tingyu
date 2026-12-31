package local.tingyu.player

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import local.tingyu.player.library.AudioAccess
import local.tingyu.player.playback.ChannelSample
import local.tingyu.player.playback.PlaybackCommand

private val blue = Color(0xff1056b6)
private val ink = Color(0xff191e26)
private val gray = Color(0xff515d70)
private val paper = Color(0xffeef0f3)

@UnstableApi
@Composable
fun ProbeScreen(app: ProbeActivity) {
    val rows by app.rows.collectAsStateWithLifecycle()
    val status by app.status.collectAsStateWithLifecycle()
    val state by app.connection.state.collectAsStateWithLifecycle()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { app.refresh() }
    var path by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    fun play(index: Int) = app.connection.send(PlaybackCommand.Play(
        rows.map { it.key }, index, if (path == 1) 6000 else 0, gapless = path == 0,
    ))

    MaterialTheme(colorScheme = lightColorScheme(primary = blue, onSurface = ink)) {
        LazyColumn(
            Modifier.fillMaxSize().background(paper).safeDrawingPadding(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("听屿", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("   /   离线播放验证", color = gray, modifier = Modifier.weight(1f))
                    TextButton(onClick = { app.connection.connect(); app.refresh() }) { Text("刷新") }
                }
            }
            if (state.entryId != null) item { NowPlaying(app) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(status, Modifier.weight(1f), color = gray)
                    if (rows.isNotEmpty()) Button(onClick = { play(0) }, enabled = state.connected) {
                        Text("播放首曲")
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            if (!AudioAccess.granted(app)) item {
                Row {
                    Button(onClick = { request.launch(AudioAccess.permission) }) { Text("重新授权") }
                    TextButton(onClick = {
                        app.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            "package:${app.packageName}".toUri()))
                    }) { Text("应用设置") }
                }
            }
            item {
                Text("下次点播的切换方式", style = MaterialTheme.typography.labelLarge, color = gray)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("无缝列表", "交叠 6 秒", "逐首播放").forEachIndexed { i, mode ->
                        FilterChip(selected = path == i, onClick = { path = i }, label = { Text(mode) })
                    }
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "收起系统探测" else "系统能力与权限探测")
                }
            }
            if (expanded) item { SystemPanel(app.system) }
            itemsIndexed(rows, key = { _, row -> row.key }) { i, row ->
                Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp))
                    .clickable(enabled = state.connected) { play(i) }.padding(16.dp)) {
                    Text(row.title, fontWeight = FontWeight.SemiBold, color = ink)
                    Text("${row.durationMs ?: "—"} ms  ·  ${row.filename}",
                        style = MaterialTheme.typography.bodySmall, color = gray)
                }
            }
        }
    }
}

@UnstableApi
@Composable
private fun NowPlaying(app: ProbeActivity) {
    val state by app.connection.state.collectAsStateWithLifecycle()
    val trace by app.trace.last.collectAsStateWithLifecycle()
    val send = app.connection::send
    var drag by remember(state.entryId) { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(22.dp)).padding(16.dp)) {
        Text(state.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        val length = state.durationMs?.toFloat() ?: 1f
        val slider = remember(length) { SliderState(0f, 0, 0f..length) }
        slider.value = drag ?: state.positionMs.toFloat().coerceIn(0f, length)
        Slider(
            state = slider,
            onValueChange = { drag = it }, enabled = state.durationMs != null,
            onValueChangeFinished = {
                drag?.let { send(PlaybackCommand.Seek(it.toLong())) }
                drag = null
            },
        )
        Text("${drag?.toLong() ?: state.positionMs} / ${state.durationMs ?: "—"} ms", color = blue)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { send(PlaybackCommand.Previous) }) { Text("上一首") }
            Button(onClick = { send(if (state.wantsPlay) PlaybackCommand.Pause else PlaybackCommand.Resume) }) {
                Text(if (state.wantsPlay) "暂停" else "播放")
            }
            TextButton(onClick = { send(PlaybackCommand.Next) }, enabled = state.canNext) { Text("下一首") }
        }
        fun ChannelSample.detail() = "$positionMs ms   ×%.2f".format(gain) + if (advancing) "   推进中" else "   静止"
        Text("A   ${trace.a.detail()}\nB   ${trace.b?.detail() ?: "待机"}\n" +
            "交接 ${trace.commits} 次   ·   焦点${trace.focus}\n发布 ${trace.publishedAt} ms",
            color = gray, style = MaterialTheme.typography.bodySmall)
        trace.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FlowRow {
            TextButton(onClick = { send(PlaybackCommand.Sleep(10_000)) }) { Text("10 秒停") }
            TextButton(onClick = { send(PlaybackCommand.StopAtEnd(true)) }) { Text("曲尾停") }
            TextButton(onClick = { send(PlaybackCommand.Sleep(null)) }) { Text("取消定时") }
        }
    }
}

@Composable
private fun SystemPanel(probe: SystemProbe) {
    var report by remember { mutableStateOf("") }
    fun inspect() { report = probe.capture().summary() }
    fun selected(uri: Uri?) { report = probe.authorize(uri) + "\n" + probe.capture().summary() }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::selected)
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::selected)
    Column {
        FlowRow {
            TextButton(onClick = ::inspect) { Text("读取当前状态") }
            TextButton(onClick = {
                runCatching { probe.toggle(); inspect() }.onFailure { report = "系统不允许显示悬浮窗" }
            }) { Text("悬浮窗测试") }
            TextButton(onClick = { file.launch(arrayOf("*/*")) }) { Text("选择文件") }
            TextButton(onClick = { tree.launch(null) }) { Text("选择目录") }
            TextButton(onClick = { probe.revoke(); inspect() }) { Text("撤销附属授权") }
        }
        Text(report, color = gray, style = MaterialTheme.typography.bodyMedium)
    }
}
