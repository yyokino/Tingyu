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
import androidx.compose.ui.draw.blur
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
import android.os.SystemClock
import androidx.compose.foundation.shape.CircleShape
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay


@Composable
fun PlayerScreen(model: HomeViewModel, home: HomeState, state: PlaybackState, open: (Page) -> Unit, back: () -> Unit) {
    val entry = state.queue.find { it.id == state.entryId }
    var queue by remember { mutableStateOf(false) }
    val c = model.connection
    if (entry == null) {
        Column {
            Spacer(Modifier.statusBarsPadding())
            Top("播放队列已清空", back)
            TextButton(onClick = { open(Page("library")) }) { Text("去选歌") }
        }
        return
    }
    val file = home.files[entry.key]
    var timer by remember { mutableStateOf(false) }
    if (timer) SleepSheet(state, c) { timer = false }
    if (queue) QueueSheet(state, c) { queue = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).aspectRatio(1.24f)
            .clickable(onClickLabel = "查看歌词") { open(Page("lyrics")) }.semantics { contentDescription = "查看歌词" }) {
            val blur = local.tingyu.player.ui.theme.LocalAppearance.current.blur
            Cover(file, if (blur) Modifier.fillMaxSize().blur(22.dp) else Modifier.fillMaxSize(), large = true)
            if (blur) Cover(file, Modifier.fillMaxHeight(.68f).aspectRatio(1f).align(Alignment.Center)
                .clip(RoundedCornerShape(16.dp)), large = true)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xBB0B1E38),
                .35f to Color.Transparent, .65f to Color.Transparent, .985f to Paper, 1f to Paper)))
            Row(Modifier.statusBarsPadding().padding(horizontal = 10.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Action(Glyph.Down, "收起", Color.White, click = back)
                Text("正在播放", fontWeight = FontWeight.Bold, color = Color.White)
                Action(Glyph.Dots, "歌曲详情", Color.White) { open(Page("details", entry.key)) }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = if (maxWidth < 320.dp) 6.dp else 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(home.byId[entry.key]?.title ?: entry.title, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(home.byId[entry.key]?.artist ?: entry.artist ?: "未知歌手", color = Muted, maxLines = 1,
                                modifier = Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis)
                            Text(file?.format ?: "未知", Modifier.padding(start = 10.dp)
                                .border(1.dp, Blue, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                                color = Blue, fontSize = 11.sp)
                        }
                    }
                    Action(Glyph.Comments, "查看评论", enabled = entry.key in home.byId) {
                        open(Page("comments", entry.key))
                    }
                    Favorite(entry.key in home.favorites) { model.favorite(entry.key) }
                }
                key(entry.id,file) {
                    val position = playbackPosition(state)
                    LyricsPreview(model,file,position) { open(Page("lyrics")) }
                    Progress(state,c,position,model,file)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    var choose by remember { mutableStateOf(false) }
                    Box {
                        val icon = when (state.mode) {
                            PlayMode.Ordered -> Glyph.Order
                            PlayMode.All -> Glyph.Repeat
                            PlayMode.One -> Glyph.One
                            PlayMode.Shuffle -> Glyph.Shuffle
                        }
                        Action(icon, state.mode.label) { choose = true }
                        DropdownMenu(choose, onDismissRequest = { choose = false }) {
                            PlayMode.entries.forEach { mode ->
                                DropdownMenuItem(text = { Text(mode.label) }, onClick = {
                                    choose = false
                                    c.edit(QueueAction.Mode(mode))
                                })
                            }
                        }
                    }
                    Action(Glyph.Prev, "上一首") { c.send(PlaybackCommand.Previous) }
                    Toggle(state, c, true)
                    Action(Glyph.Next, "下一首", enabled = state.canNext) { c.send(PlaybackCommand.Next) }
                    Action(Glyph.Queue, "播放队列") { queue = true }
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { timer = true }) {
                        Text(if (state.stopAtEnd || state.deadline != null) "定时中" else "定时")
                    }
                    TextButton(onClick = { open(Page("library")) }) { Text("曲库") }
                    TextButton(onClick = { open(Page("add", entry.key)) }) { Text("加入歌单") }
                    TextButton(onClick = { open(Page("details", entry.key)) }) { Text("详情") }
                }
            }
        }
    }
}

@Composable
internal fun playbackPosition(state: PlaybackState): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.isPlaying, lifecycle) {
        if (state.isPlaying) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { now = SystemClock.elapsedRealtime(); delay(60) }
        }
    }
    return PlaybackClock.positionMs(state,now)
}

@Composable
private fun Progress(state: PlaybackState, c: PlaybackConnection, position: Long, model: HomeViewModel, file: MediaFileEntity?) {
    val duration = state.durationMs
    var drag by remember(state.entryId) { mutableStateOf<Float?>(null) }
    val fraction = drag ?: if (duration == null) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
    val slider = remember(state.entryId) { SliderState(0f) }
    slider.value = fraction
    val wave = if (file == null) null else remember(file) {
        model.app.waveforms.observe(file.trackId,file.fileRevision)
    }.collectAsStateWithLifecycle(null).value
    Box(contentAlignment = Alignment.Center) {
    if (wave != null && wave.peaks.isNotEmpty()) Waveform(wave.peaks,fraction)
    Slider(state = slider, onValueChange = { drag = it }, enabled = duration != null,
        colors = if (wave == null || wave.peaks.isEmpty()) SliderDefaults.colors() else SliderDefaults.colors(
            activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
        modifier = Modifier.semantics { contentDescription = "播放进度" },
        onValueChangeFinished = {
            if (duration != null) drag?.let { c.send(PlaybackCommand.Seek((it * duration).toLong())) }
            drag = null
        })
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Line(time(if (drag != null && duration != null) (fraction * duration).toLong() else position), Muted, true)
        Line(time(duration), Muted, true)
    }
}
