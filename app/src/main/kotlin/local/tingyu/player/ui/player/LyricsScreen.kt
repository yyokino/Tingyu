@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import local.tingyu.player.db.*
import local.tingyu.player.metadata.*
import local.tingyu.player.ui.*

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextAlign
import local.tingyu.player.lyrics.*
import local.tingyu.player.playback.*
import local.tingyu.player.ui.settings.lyricStyle

@Composable
fun LyricsScreen(model: HomeViewModel,home: HomeState,state: PlaybackState,open: (Page) -> Unit,back: () -> Unit) {
    val entry = state.queue.find { it.id == state.entryId }
    if (entry == null) { Top("播放队列已清空",back); return }
    val file = home.files[entry.key]
    val c = model.connection
    val style = lyricStyle(model)
    val motion = local.tingyu.player.ui.theme.LocalAppearance.current.motion
    val height = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val compact = with(androidx.compose.ui.platform.LocalDensity.current) { height.toDp() < 410.dp }
    // 写入首个字段时 file 会刷新，保留对话框直到另一项也保存完成。
    var cloud by remember(entry.id) { mutableStateOf(false) }
    if (cloud && file != null) CloudDialog(model.app.cloud,file,home.byId[entry.key],null,
        dismiss = { cloud = false },saved = { cloud = false })
    key(entry.id,file) {
        val lyrics = timeline(model,file)
        val position = playbackPosition(state)
        val offset by remember { model.lyrics.offset(entry.key) }.collectAsStateWithLifecycle(0L)
        val scope = rememberCoroutineScope()
        var aligning by remember(lyrics) { mutableStateOf(false) }
        var tooFar by remember(lyrics) { mutableStateOf(false) }
        fun match() = open(Page("match",entry.key,"lyrics"))
        Column(Modifier.fillMaxSize()) {
            val track = home.byId[entry.key]
            val readings = lyricsHeader(model, entry.key, track?.title ?: entry.title,
                file?.displayName, track?.album, file?.relativeDir, lyrics, back, ::match)
            if (!compact) Row(Modifier.padding(horizontal = 20.dp),verticalAlignment = Alignment.CenterVertically) {
                Cover(file,Modifier.size(48.dp).clickable(onClick = back))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Line(home.byId[entry.key]?.title ?: entry.title,Ink)
                    Line(home.byId[entry.key]?.artist ?: "未知歌手",Muted,true)
                }
                Text(time(position),color = Blue)
            }
            Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment = Alignment.Center) {
                if (lyrics == null) Text("正在读取歌词…")
                else if (lyrics.lines.isEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val status by model.cloudStatus.collectAsStateWithLifecycle()
                    Text(status?.takeIf { it.first == entry.key }?.second ?: "暂无歌词",color = Muted)
                    if (file != null) Button(onClick = { cloud = true }) { Text("歌词匹配") }
                    TextButton(onClick = ::match) { Text("搜索歌词") }
                } else {
                    val frame = lyrics.frame(position,offset)
                    val list = rememberLazyListState()
                    var browsing by remember { mutableStateOf(false) }
                    val dragging by list.interactionSource.collectIsDraggedAsState()
                    LaunchedEffect(dragging) { if (dragging) browsing = true }
                    suspend fun scroll(i: Int) {
                        if (motion == 0 || motion == 1 && kotlin.math.abs(list.firstVisibleItemIndex-i) > 1)
                            list.scrollToItem(i)
                        else list.animateScrollToItem(i)
                    }
                    LaunchedEffect(frame.index,browsing,motion,aligning,readings != null) {
                        if (!browsing && !aligning && lyrics.timed) scroll(frame.index.coerceAtLeast(0))
                    }
                    BoxWithConstraints {
                        LazyColumn(Modifier.fillMaxSize(),state = list,
                            contentPadding = PaddingValues(horizontal = 22.dp,vertical = maxHeight * .36f)) {
                            itemsIndexed(lyrics.lines) { i,line ->
                                val active = i == frame.index
                                val color = if (active) Blue else Muted
                                val jump = if (line.ms != null && aligning) Modifier.clickable(onClickLabel = "将本行对齐到当前播放位置") {
                                    val now = c.state.value
                                    if (now.entryId != entry.id) return@clickable
                                    val at = PlaybackClock.positionMs(now, android.os.SystemClock.elapsedRealtime())
                                    val shift = alignmentOffset(line.ms, at)
                                    tooFar = shift == null
                                    if (shift != null) {
                                        scope.launch { model.lyrics.adjust(entry.key,shift) }
                                        aligning = false
                                        browsing = false
                                    }
                                } else if (line.ms != null && state.durationMs != null) Modifier.clickable {
                                    browsing = false
                                    c.send(PlaybackCommand.Seek(seekMs(line.ms,offset,state.durationMs)))
                                    scope.launch { scroll(i) }
                                } else Modifier
                                Column(Modifier.fillMaxWidth().semantics { selected = active }.then(jump).padding(vertical = (style.gap/2).dp)
                                    .heightIn(min = 48.dp),verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    val text = buildAnnotatedString {
                                        append(line.text)
                                        if (active && frame.highlight > 0)
                                            addStyle(SpanStyle(color = Blue),0,frame.highlight)
                                    }
                                    Text(text, textDecoration = if (active) androidx.compose.ui.text.style.TextDecoration.Underline else null, color = if (active && line.words.isNotEmpty()) Ink else color,
                                        fontWeight = if (active) FontWeight.ExtraBold else if (style.bold) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = style.size.sp,lineHeight = (style.size*1.4f).sp,textAlign = TextAlign.Center)
                                    val pronunciation = readings?.getOrNull(i)
                                    if (pronunciation != null) {
                                        val size = (style.size * .72f).coerceAtLeast(12f)
                                        Text(pronunciation, color = color, textAlign = TextAlign.Center,
                                            fontSize = size.sp, lineHeight = (size * 1.35f).sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                                    }
                                    if (style.bilingual && line.translation != null && line.translation != pronunciation)
                                        Text(line.translation,color = color,textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                    if (!aligning && browsing && lyrics.timed) FilledTonalButton(onClick = { browsing = false },
                        modifier = Modifier.align(Alignment.BottomCenter)) { Text("回到当前行") }
                }
            }
            if (aligning) Row(Modifier.fillMaxWidth().padding(start = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(if (tooFar) "相差超过 60 秒，请核对歌词版本" else "听到哪一句就点哪一句，整首歌词会一起移动",
                    Modifier.weight(1f),color = Blue,fontSize = 14.sp)
                TextButton(onClick = { aligning = false }) { Text("取消") }
            } else if (lyrics?.timed == true) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.Center,verticalAlignment = Alignment.CenterVertically) {
                fun set(ms: Long) { scope.launch { model.lyrics.adjust(entry.key,ms) } }
                TextButton(onClick = { set(offset-100) }) { Text("延后") }
                Text((if (offset > 0) "+" else "") + "$offset ms",color = Blue)
                TextButton(onClick = { set(offset+100) }) { Text("提前") }
                TextButton(onClick = { aligning = true; tooFar = false }) { Text("校准") }
                TextButton(onClick = { set(0) }) { Text("重置") }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly,verticalAlignment = Alignment.CenterVertically) {
                Action(Glyph.Prev,"上一首") { c.send(PlaybackCommand.Previous) }
                Toggle(state,c)
                Action(Glyph.Next,"下一首",enabled = state.canNext) { c.send(PlaybackCommand.Next) }
            }
        }
    }
}
