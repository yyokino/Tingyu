package local.tingyu.player.ui.player

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import kotlinx.coroutines.*
import local.tingyu.player.comments.*
import local.tingyu.player.db.TrackEntity
import local.tingyu.player.metadata.MatchQuery
import local.tingyu.player.ui.*
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// 在播放页点开时固定曲目标识。三个平台各自保留搜索、来源、排序与滚动位置。
private class CommentTab(val site: CommentSite) {
    var target by mutableStateOf<CommentTarget?>(null)
    var input by mutableStateOf("")
    var options by mutableStateOf(emptyList<CommentTarget>())
    var error by mutableStateOf("")
    var editing by mutableStateOf(false)
    var action by mutableStateOf<Request?>(Request.Start)
    var sort by mutableStateOf(if (site == CommentSite.KuGou) CommentSort.Mixed else CommentSort.Hot)
    val lists = mutableStateMapOf<CommentSort,Reading>()

    sealed interface Request {
        data object Start : Request
        data class Search(val query: String) : Request
        data class Save(val value: CommentTarget) : Request
    }

    suspend fun resolve(repo: CommentRepository,track: TrackEntity,request: Request) {
        error = ""
        try {
            val selected = when (request) {
                Request.Start -> {
                    input = repo.keywords(track)
                    repo.bound(track,site) ?: run {
                        if (input.isEmpty()) return
                        // 歌手缺失时只列候选，B 站也必须由用户确认视频。
                        val matches = repo.search(track,site,input)
                        options = matches.candidates
                        matches.exact?.also { repo.choose(track.trackId,it) }
                    }
                }
                is Request.Search -> {
                    options = emptyList()
                    options = repo.search(track,site,request.query).candidates
                    null
                }
                is Request.Save -> request.value.also { repo.choose(track.trackId,it) }
            }
            currentCoroutineContext().ensureActive()
            if (selected != null) {
                if (selected != target) lists.clear()
                target = selected
                editing = false
            } else if (options.isEmpty()) error = "没有找到匹配项，试试其他关键词"
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            error = when {
                request is Request.Save -> "未能保存选择，请重试"
                site == CommentSite.Bili && e is IOException -> e.message ?: "请核对视频链接"
                e is IllegalArgumentException -> "请填写歌名、歌手或有效的歌曲信息"
                else -> "搜索失败，请检查网络后重试"
            }
        } finally {
            if (currentCoroutineContext().isActive) action = null
        }
    }
}

private class Reading {
    val position = LazyListState()
    var snapshot by mutableStateOf<CommentSnapshot?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var force by mutableIntStateOf(0)
    private var handled = 0

    suspend fun load(repo: CommentRepository,target: CommentTarget,sort: CommentSort) {
        busy = true
        error = ""
        try {
            val withLogin = target.site == CommentSite.Bili && BiliSession.saved()
            snapshot = (snapshot ?: repo.cache.read(target,sort))?.takeIf { !it.withLogin || withLogin }
            val requested = force != handled
            if (!requested && snapshot?.fresh(System.currentTimeMillis(),withLogin) == true) return
            handled = force
            val latest = repo.refresh(target,sort)
            currentCoroutineContext().ensureActive()
            if (latest.page.notice != null && snapshot?.withLogin == latest.withLogin &&
                (snapshot?.page?.rows?.size ?: 0) > latest.page.rows.size) {
                error = "刷新只返回部分评论，已保留上次的列表"
            } else {
                snapshot = latest
                if (requested) position.scrollToItem(0)
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val reason = if (e is MusicAccessException || (target.site == CommentSite.Bili && e is IOException)) e.message else null
            error = (reason ?: "评论加载失败，请检查网络后重试") +
                if (snapshot != null) " · 当前为离线缓存" else ""
        } finally { busy = false }
    }
}

@Composable
internal fun CommentScreen(repo: CommentRepository,track: TrackEntity?,back: () -> Unit) {
    if (track == null) {
        Column { Top("歌曲评论",back); Text("曲目暂不可用",Modifier.padding(20.dp)) }
        return
    }
    val tabs = remember(track.trackId) { CommentSite.entries.map(::CommentTab) }
    var tab by remember(tabs) { mutableStateOf(tabs.first()) }
    val target = tab.target
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    var web by remember(tab) { mutableStateOf<String?>(null) }
    val picking = target == null || tab.editing
    val reading = if (picking) null else tab.lists.getOrPut(tab.sort) { Reading() }

    fun open(url: String?) {
        if (url == null) return
        try { context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri())) }
        catch (_: Exception) { Toast.makeText(context,"没有可打开此页面的应用",Toast.LENGTH_SHORT).show() }
    }

    fun closePicker() {
        tab.action = null
        tab.editing = false
        focus.clearFocus()
    }
    BackHandler(tab.editing) { closePicker() }
    LaunchedEffect(tab,tab.action,web) {
        if (web == null) tab.action?.let { tab.resolve(repo,track,it) }
    }
    LaunchedEffect(tab,reading,target,reading?.force,web) {
        if (web == null && reading != null && target != null) reading.load(repo,target,tab.sort)
    }

    Column(Modifier.fillMaxSize()) {
        Top("歌曲评论",{ if (tab.editing) closePicker() else back() }) {
            if (reading != null) Action(Glyph.Refresh,"刷新评论",Blue,!reading.busy) { reading.force++ }
        }
        Text(listOfNotNull(track.title,track.artist).joinToString(" · "),Modifier.padding(horizontal = 20.dp),
            color = Muted,fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(horizontal = 16.dp,vertical = 8.dp)) {
            for (item in tabs) {
                val active = item == tab
                Column(Modifier.weight(1f).selectable(active,role = Role.Tab,onClick = {
                    focus.clearFocus()
                    tab = item
                }).heightIn(min = 48.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(item.site.label,Modifier.padding(vertical = 10.dp),color = if (active) Blue else Muted,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,fontSize = 16.sp)
                    if (active) Box(Modifier.width(32.dp).height(3.dp).background(Blue,RoundedCornerShape(2.dp)))
                }
            }
        }
        key(tab) {
            if (tab.site == CommentSite.Bili) {
                BiliControls(repo.cache,web,show = { focus.clearFocus(); web = it }) { selection,changed ->
                    web = null
                    if (changed) {
                        // 切换会话时重新请求，不能让匿名缓存的有效期挡住登录后的列表。
                        tab.lists.clear()
                        tab.lists[tab.sort] = Reading().apply { force++ }
                    }
                    if (selection != null) tab.input = selection
                    if (picking && (selection != null || changed) && tab.input.isNotBlank()) {
                        tab.action = CommentTab.Request.Search(tab.input)
                    }
                }
            }
            if (target == null || reading == null) {
                SourcePicker(tab,{ web = it },::closePicker)
            } else {
                CommentList(tab,reading,target,onChange = {
                    tab.editing = true
                    tab.error = ""
                },onOpen = {
                    if (target.site == CommentSite.Bili) web = target.url() else open(target.url())
                })
            }
        }
    }
}

@Composable
private fun SourcePicker(tab: CommentTab,open: (String) -> Unit,cancel: () -> Unit) {
    val focus = LocalFocusManager.current
    val video = tab.site == CommentSite.Bili
    val busy = tab.action != null
    val label = when (tab.site) {
        CommentSite.NetEase -> "歌名、歌手、网易云链接或 ID"
        CommentSite.KuGou -> "歌名或歌手"
        CommentSite.Bili -> "关键词、视频链接或 BV 号"
    }
    val position = rememberLazyListState()
    LaunchedEffect(tab.options) { position.scrollToItem(0) }
    LazyColumn(state = position,contentPadding = PaddingValues(horizontal = 18.dp,vertical = 6.dp)) {
        item {
            Text(if (video) "选择关联视频" else "选择歌曲版本",fontSize = 19.sp,fontWeight = FontWeight.Bold)
            Text(if (video) "每首歌记住一个视频，之后可更换。" else "仅用于查看评论，不会更改封面或歌词。",
                color = Muted,fontSize = 14.sp,modifier = Modifier.padding(vertical = 6.dp))
            OutlinedTextField(tab.input,{ if (it.length <= 2048) tab.input = it },modifier = Modifier.fillMaxWidth(),
                label = { Text(label) },singleLine = true,enabled = !busy,
                trailingIcon = { if (tab.input.isNotEmpty()) Action(Glyph.Close,"清空",enabled = !busy) { tab.input = "" } })
            FlowRow(Modifier.padding(vertical = 6.dp),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { focus.clearFocus(); tab.action = CommentTab.Request.Search(tab.input) },
                    enabled = !busy && tab.input.isNotBlank()) { Text("搜索") }
                if (video) TextButton(onClick = {
                    val query = tab.input.takeIf { MatchQuery.safe(it,null) != null }.orEmpty()
                    open("https://search.bilibili.com/all?keyword=" + URLEncoder.encode(query,"UTF-8"))
                }) { Text("网页搜索") }
                if (tab.editing) TextButton(onClick = cancel) { Text("取消") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (tab.error.isNotEmpty()) Text(tab.error,color = Muted,modifier = Modifier.padding(vertical = 8.dp))
        }
        items(tab.options,key = { it.id }) { option ->
            CommentCandidate(option) {
                if (!busy) { focus.clearFocus(); tab.action = CommentTab.Request.Save(option) }
            }
        }
    }
}

@Composable
private fun CommentList(tab: CommentTab,reading: Reading,target: CommentTarget,onChange: () -> Unit,onOpen: () -> Unit) {
    val snapshot = reading.snapshot
    val rows = snapshot?.page?.rows.orEmpty()
    LazyColumn(state = reading.position,contentPadding = PaddingValues(horizontal = 16.dp,vertical = 4.dp)) {
        item {
            CommentSource(target,onChange,onOpen)
            val sorts = if (tab.site == CommentSite.KuGou) listOf(CommentSort.Mixed)
                else listOf(CommentSort.Hot,CommentSort.Latest)
            FlowRow(Modifier.padding(top = 10.dp),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (sort in sorts) {
                    FilterChip(selected = tab.sort == sort,onClick = { tab.sort = sort },label = {
                        Text(if (tab.site == CommentSite.Bili && sort == CommentSort.Hot) "热门 · 按赞数" else sort.label)
                    })
                }
            }
            if (tab.sort == CommentSort.Mixed) Text("酷狗提供综合排序，最多展示 50 条。",fontSize = 13.sp,color = Muted)
            if (snapshot != null) {
                val updated = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(snapshot.saved))
                Text("${rows.size} 条 · $updated 更新",fontSize = 13.sp,color = Muted,
                    modifier = Modifier.padding(vertical = 6.dp))
                snapshot.page.notice?.let {
                    // 旧版缓存可能仍包含外部登录提示。
                    val notice = if (tab.site == CommentSite.Bili && "前往 B 站" in it)
                        "B 站仅返回了部分评论。" else it
                    Text(notice,color = Muted,fontSize = 14.sp)
                }
            }
            if (reading.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (reading.error.isNotEmpty()) {
                Text(reading.error,color = Muted,modifier = Modifier.padding(top = 10.dp))
                TextButton(onClick = { reading.force++ },enabled = !reading.busy) { Text("重试") }
            } else if (!reading.busy && snapshot != null && rows.isEmpty()) {
                Text("暂无${tab.sort.label}评论",color = Muted,modifier = Modifier.padding(vertical = 18.dp))
            }
        }
        items(rows,key = { "${target.id}-${tab.sort}-${it.id}" }) { CommentRow(it) }
    }
}
