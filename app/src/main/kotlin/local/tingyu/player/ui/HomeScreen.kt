@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui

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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.runtime.saveable.rememberSaveable


@Composable
private fun Skyline() {
    val ridges = remember { listOf(
        "M-5 91L50 84 102 87 164 76 200 60 211 62 238 50 249 53 282 40 312 48 367 24V140H-5Z",
        "M74 102L163 86 205 88 217 80 236 81 262 65 279 68 293 60 307 62 328 55 361 53V140H74Z",
        "M186 32q7 0 10 5 2-6 10-7m-35 14q5 0 7 3 1-4 6-5m30-23q4 0 6 3 2-4 6-4",
    ).map { PathParser().parsePathString(it).toPath() } }
    val paper = Paper
    val sky = if (paper.luminance() < .5f) Color(0xFF1A395E) else Color(0xFFD5EBFF)
    Canvas(Modifier.fillMaxWidth().height(174.dp)) {
        drawRect(Brush.verticalGradient(listOf(sky, paper)))
        scale(size.width/360, size.height/140, Offset.Zero) {
            drawCircle(Color(0xFFFFFBEB), 17f, Offset(242f,49f))
            val wash = Brush.verticalGradient(listOf(Color(0x8079B4ED), Color.Transparent), 25f, 138f)
            ridges.take(2).forEach { drawPath(it, wash) }
            drawPath(ridges[2], Color(0xFF527DA8), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f))
        }
    }
}

@Composable
fun HomeScreen(model: HomeViewModel, home: HomeState, open: (Page) -> Unit, grant: () -> Unit) {
    val motion = local.tingyu.player.ui.theme.LocalAppearance.current.motion
    var introduced by rememberSaveable { mutableStateOf(false) }
    val logo = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(motion) {
        if (!introduced && motion > 0) {
            introduced = true
            logo.snapTo(1f)
            logo.animateTo(0f, androidx.compose.animation.core.tween(if (motion == 1) 280 else 620))
        } else {
            introduced = true
            logo.snapTo(0f)
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Box {
                Skyline()
                Image(androidx.compose.ui.res.painterResource(local.tingyu.player.R.drawable.ic_wave),
                    null,Modifier.align(Alignment.TopCenter).statusBarsPadding().size(56.dp)
                        .graphicsLayer { alpha = logo.value })
                Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 84.dp)) {
                        Text("我的音乐", Modifier.weight(1f).padding(start = 6.dp), fontWeight = FontWeight.Bold, fontSize = 28.sp)
                        Action(Glyph.Settings, "设置") { open(Page("settings")) }
                        Action(Glyph.Search, "搜索") { open(Page("search")) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        Shortcut("全部音乐", Glyph.Library, Blue) { open(Page("library")) }
                        Shortcut("我的收藏", Glyph.Like, Rose) { open(Page("favorites")) }
                        Shortcut("随机听歌", Glyph.Shuffle, Color(0xFF345782), home.randomEnabled) {
                            model.play(home.ready, home.ready.random().trackId, PlayMode.Shuffle)
                        }
                    }
                }
            }
        }
        item {
            val scan = home.scan
            val message = when (scan.status) {
                ScanStatus.Denied -> "允许读取本机音频，即可离线听歌。"
                ScanStatus.Scanning -> "正在扫描本机音频 · ${scan.processed} 首"
                ScanStatus.Empty -> "暂无可播歌曲，请添加音乐或检查扫描设置。"
                ScanStatus.Failed -> "扫描中断，已保留原曲库。"
                ScanStatus.Offline -> "部分存储设备离线，请接入后刷新。"
                ScanStatus.Ready -> null
            }
            if (message != null) Row(Modifier.padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = Muted, fontSize = 14.sp)
                when (scan.status) {
                    ScanStatus.Denied -> TextButton(onClick = grant) { Text("授权访问") }
                    ScanStatus.Scanning -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else -> TextButton(onClick = { model.refresh() }) { Text("刷新") }
                }
            }
            Heading("最近播放", "全部", Glyph.Right) { open(Page("library", Category.Recent.name)) }
            val preview = home.recent.take(3)
            if (preview.isEmpty()) Hint("听过的歌曲会显示在这里")
            else Row(Modifier.padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (track in preview) {
                    val playable = track.state == "ready" && scan.status != ScanStatus.Denied
                    Column(Modifier.weight(1f).clickable {
                        if (playable) model.play(home.recent, track.trackId)
                        else open(Page("details", track.trackId))
                    }) {
                        Cover(home.files[track.trackId], Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
                        Spacer(Modifier.height(8.dp))
                        Line(track.title)
                        Line(if (playable) track.artist ?: "未知歌手" else "暂不可用", Muted, true)
                    }
                }
                repeat(3 - preview.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        item {
            Heading("我的歌单", "新建", Glyph.Plus) { open(Page("edit")) }
            if (home.lists.isEmpty()) Hint("新建歌单，收录喜欢的音乐")
        }
        items(home.lists, key = { it.playlistId }) { list ->
            val ids = home.members[list.playlistId].orEmpty()
            Row(Modifier.fillMaxWidth().clickable { open(Page("list", list.playlistId)) }
                .padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(home.files[ids.firstOrNull()], Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Line(list.name)
                    Line("${ids.size} 首歌曲", Muted, true)
                }
                Symbol(Glyph.Right, Muted, 18.dp)
            }
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, Modifier.padding(horizontal = 22.dp, vertical = 14.dp), color = Muted, fontSize = 14.sp)
}

@Composable
private fun Heading(title: String, action: String, icon: Glyph, click: () -> Unit) {
    Row(Modifier.padding(start = 22.dp, end = 12.dp, top = 17.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 21.sp)
        TextButton(onClick = click) {
            if (icon == Glyph.Plus) Symbol(icon, Blue, 16.dp)
            Text(action)
            if (icon == Glyph.Right) Symbol(icon, Blue, 16.dp)
        }
    }
}

@Composable
private fun RowScope.Shortcut(name: String, icon: Glyph, color: Color, enabled: Boolean = true, click: () -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, onClick = click)
        .padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).background(if (enabled) color else Muted, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center) { Symbol(icon, if (color.luminance() > .35f) Color.Black else Color.White, 25.dp) }
        Text(name, Modifier.padding(top = 8.dp), color = if (enabled) Ink else Muted,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
