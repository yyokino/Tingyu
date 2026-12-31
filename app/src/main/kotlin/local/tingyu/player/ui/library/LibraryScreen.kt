@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.library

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
import local.tingyu.player.history.RankingPeriod
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedContent
import local.tingyu.player.ui.theme.LocalAppearance


@Composable
fun LibraryScreen(model: HomeViewModel, home: HomeState, page: Page, open: (Page) -> Unit, back: () -> Unit) {
    val search = page.name == "search"
    var category by rememberSaveable {
        mutableStateOf(if (search) Category.Songs else Category.entries.find { it.name == page.id } ?: Category.Added)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var period by rememberSaveable { mutableStateOf(RankingPeriod.Week) }
    val stream = remember(category, query, period) { model.library.observe(category, query, period) }
    val result by key(stream) { stream.collectAsStateWithLifecycle(null) }
    val rows = result.orEmpty()
    val selected = rows.find { it.id == group }
    val grouped = category == Category.Artists || category == Category.Albums
    val tracks = remember(rows, selected) {
        if (grouped) selected?.tracks.orEmpty() else rows.flatMap { it.tracks }
    }
    val list = key(category, query, period, group) { rememberLazyListState() }
    var locate by rememberSaveable { mutableStateOf(page.extra) }
    LaunchedEffect(locate, tracks) {
        if (locate.isEmpty() || result == null) return@LaunchedEffect
        val at = tracks.indexOfFirst { it.trackId == locate }
        if (at >= 0) list.scrollToItem(at)
        locate = ""
    }
    fun leave() { if (group == null) back() else group = null }
    androidx.activity.compose.BackHandler(group != null) { group = null }
    LaunchedEffect(rows, result == null) {
        if (result != null && selected == null && group != null) group = null
    }
    Column {
        Top(selected?.title ?: if (search) "搜索" else "本地音乐", ::leave,
            if (!search && home.currentTrackId != null) 96.dp else 54.dp) {
            Row {
                LocateSong(home, tracks, list, open)
                if (!search) Action(Glyph.Search, "搜索") { open(Page("search")) }
            }
        }
        if (search) SearchScreen(query) { query = it }
        else if (group == null) {
            LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
                items(Category.entries.toList()) { tab ->
                    TabLabel(tab.label, category == tab) { category = tab }
                }
            }
            if (category == Category.Ranking) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp)) {
                RankingPeriod.entries.forEach { TabLabel(it.label, period == it) { period = it } }
            }
        }
        if (result == null) Hint("正在读取曲库…")
        else if (rows.isEmpty()) Hint(when {
            query.isNotEmpty() -> "没有找到相关歌曲"
            category == Category.Ranking -> "听完一首歌的不同片段累计达到一半后计入排行"
            category == Category.Recent -> "还没有播放记录"
            home.scan.status == ScanStatus.Denied -> "请回到首页授权访问本机音频"
            else -> "暂无歌曲，请在设置中刷新曲库"
        })
        else key(category, query, period) {
            if (grouped) {
                val motion = LocalAppearance.current.motion
                AnimatedContent(selected, contentKey = { it?.id }, label = "曲库分组",
                    transitionSpec = { pageMotion(motion, back = targetState == null) }) { item ->
                    Box(Modifier.fillMaxSize().background(Paper)) {
                        if (item == null) Groups(rows, home, category == Category.Albums) { group = it }
                        else Songs(model, home, item.tracks, open, list)
                    }
                }
            } else {
                val ranks = if (category == Category.Ranking) rows.associate { it.id to it.plays } else emptyMap()
                Songs(model, home, tracks, open, list, if (category == Category.Songs && !search) rows else emptyList(),
                    ranks, search && query.isNotBlank() && tracks.size == 1)
            }
        }
    }
}

@Composable
fun TabLabel(text: String, active: Boolean, click: () -> Unit) {
    Column(Modifier.clickable(onClick = click).semantics { selected = active }
        .heightIn(min = 48.dp).padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text(text, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) Blue else Muted)
        Spacer(Modifier.height(5.dp))
        Box(Modifier.width(21.dp).height(3.dp).background(if (active) Blue else Color.Transparent))
    }
}

@Composable
private fun Groups(rows: List<LibraryRow>, home: HomeState, albums: Boolean, select: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(rows.chunked(if (albums) 2 else 1)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (group in pair) {
                    val first = group.tracks.first()
                    val tile = Modifier.weight(1f).clickable { select(group.id) }
                    if (albums) Column(tile) {
                        Cover(home.files[first.trackId], Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
                        Line(group.title)
                        Line(first.albumArtist ?: first.artist ?: "未知歌手", Muted, true)
                    } else Row(tile, verticalAlignment = Alignment.CenterVertically) {
                        Cover(home.files[first.trackId], Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape))
                        Column(Modifier.padding(start = 12.dp)) {
                            Line(group.title)
                            Line("${group.tracks.size} 首", Muted, true)
                        }
                    }
                }
                if (albums && pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun LocateSong(home: HomeState, tracks: List<TrackEntity>, list: LazyListState, open: (Page) -> Unit) {
    val id = home.currentTrackId ?: return
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    Action(Glyph.Locate, "定位当前歌曲", Blue) {
        val at = tracks.indexOfFirst { it.trackId == id }
        when {
            at >= 0 -> scope.launch { list.scrollToItem(at) }
            home.byId[id]?.state == "ready" -> open(Page("library", Category.Added.name, id))
            else -> android.widget.Toast.makeText(context, "当前歌曲暂不在曲库中", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun Songs(model: HomeViewModel, home: HomeState, tracks: List<TrackEntity>, open: (Page) -> Unit,
          list: LazyListState, index: List<LibraryRow> = emptyList(), ranks: Map<String,Long?> = emptyMap(),
          singleHit: Boolean = false) {
    var removing by remember { mutableStateOf<TrackEntity?>(null) }
    removing?.let { track ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text("从曲库移除这首歌？") },
            text = { Text("《${track.title}》会从曲库和播放队列移除。手机原文件、收藏和歌单记录会保留，可在设置的「音乐扫描」中恢复。") },
            confirmButton = { TextButton(onClick = {
                removing = null
                model.setRemoved(track.trackId, true)
            }) { Text("确认移除", color = Rose) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } })
    }
    val scope = rememberCoroutineScope()
    val letters = remember(index) { index.map { it.initial }.distinct() }
    if (letters.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
        items(letters) { key ->
            TextButton(onClick = { scope.launch { list.scrollToItem(index.indexOfFirst { it.initial == key }) } },
                modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text(key) }
        }
    }
    LazyColumn(state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
        itemsIndexed(tracks, key = { _, t -> t.trackId }) { i, t ->
            val id = t.trackId
            val active = id == home.currentTrackId
            val playable = t.state == "ready" && home.scan.status != ScanStatus.Denied
            Row(Modifier.background(if (active) Blue.copy(alpha = .10f) else Color.Transparent, RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).semantics { selected = active }.clickable {
                    when {
                        !playable -> open(Page("details", id))
                        singleHit -> model.connection.playSearchHit(id)
                        else -> model.play(tracks, id)
                    }
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (id in ranks) Text("${i + 1}  ", color = Blue)
                    Cover(home.files[id], Modifier.size(48.dp).clip(RoundedCornerShape(9.dp)))
                    Column(Modifier.padding(start = 10.dp)) {
                        Line(t.title, if (active) Blue else Ink)
                        val note = when {
                            !playable -> "暂不可用"
                            active -> "当前歌曲 · " + (ranks[id]?.let { "$it 次" } ?: time(t.durationMs))
                            id in ranks -> "${ranks[id]} 次"
                            id in home.copies -> "疑似重复"
                            else -> time(t.durationMs)
                        }
                        Line("${t.artist ?: "未知歌手"} · $note", Muted, true)
                    }
                }
                Favorite(id in home.favorites) { model.favorite(id) }
                var menu by remember { mutableStateOf(false) }
                Box {
                    Action(Glyph.Dots, "更多操作") { menu = true }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("歌曲详情") }, onClick = { menu = false; open(Page("details", id)) })
                        DropdownMenuItem(text = { Text("加入歌单") }, onClick = { menu = false; open(Page("add", id)) })
                        DropdownMenuItem(text = { Text("下一首播放") }, enabled = playable, onClick = {
                            menu = false
                            if (home.entryId == null) model.play(listOf(t), id)
                            else model.connection.edit(QueueAction.Insert(Entry("", id, t.title, t.durationMs)))
                        })
                        DropdownMenuItem(text = { Text("从曲库移除", color = Rose) }, onClick = {
                            menu = false
                            removing = t
                        })
                    }
                }
            }
        }
    }
}
