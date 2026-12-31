@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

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

import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import androidx.core.net.toUri
import local.tingyu.player.lyrics.*
import local.tingyu.player.ui.settings.CloudAutoSwitch

@Composable
fun MatchScreen(model: HomeViewModel,home: HomeState,page: Page,back: () -> Unit) {
    val file = home.files[page.id]
    val app = model.app
    val scope = rememberCoroutineScope()
    var field by remember { mutableStateOf(Field.entries.find { it.key == page.extra } ?: Field.Title) }
    var message by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var input by remember(field) { mutableStateOf("") }
    val choices by remember(page.id) { app.database.metadata().observe(page.id) }.collectAsStateWithLifecycle(emptyList())
    val selected = choices.find { it.field == field.key && it.manual }
    val track = home.byId[page.id]
    var paste by remember(page.id) { mutableStateOf(false) }
    var cloudQuery by remember(page.id) { mutableStateOf<String?>(null) }
    var draft by remember(page.id) { mutableStateOf<LyricDraft?>(null) }
    fun choose(ref: SourceRef?,target: Field = field) {
        scope.launch {
            message = try {
                if (ref?.type == "file") withContext(Dispatchers.IO) {
                    app.contentResolver.takePersistableUriPermission(ref.value.toUri(),FLAG_GRANT_READ_URI_PERMISSION)
                }
                app.choices.choose(page.id,target,ref)
                if (ref == null) "已恢复自动匹配" else "已更新${target.label}"
            } catch (_: Exception) { ensureActive(); "保存失败，请检查文件授权后重试" }
        }
    }
    if (paste || draft != null) LyricsImportDialog(
        target = listOfNotNull(track?.title,track?.artist).joinToString(" · "),
        duration = track?.durationMs, initial = draft,
        dismiss = { paste = false; draft = null },
        matchLink = { paste = false; cloudQuery = it },
        confirm = { paste = false; draft = null; choose(it, Field.Lyrics) })
    var picking by remember(page.id) { mutableStateOf<Field?>(null) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val target = picking
        picking = null
        if (uri != null && target != null) scope.launch {
            try {
                val kind = if (target == Field.Cover) CacheKind.Cover else CacheKind.Lyrics
                val ref = SourceRef(uri.toString(),"file")
                val preview = withContext(Dispatchers.IO) {
                    val data = app.metadata.readDocument(uri,kind)
                    if (kind == CacheKind.Cover) {
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,o)
                        require(o.outWidth > 0 && o.outHeight > 0)
                        null
                    } else requireNotNull(LyricsImport.preview(LyricsImport.decode(data), fromFile = true))
                }
                if (preview != null) draft = LyricDraft(ref,preview) else choose(ref,target)
            } catch (_: Exception) { ensureActive(); message = "无法读取，请选择有效图片或文本歌词" }
        }
    }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) try {
            app.contentResolver.takePersistableUriPermission(uri,FLAG_GRANT_READ_URI_PERMISSION)
            model.refresh()
            message = "已授权，仅匹配歌曲所在目录的同名资料和归属明确的封面"
        } catch (_: Exception) { message = "未获得目录访问权限" }
    }
    Column {
        Top("重新匹配",back)
        if (file == null) { Hint("暂时找不到原文件，请先刷新曲库"); return }
        if (cloudQuery != null) CloudDialog(app.cloud,file,track,cloudQuery?.ifBlank { null },
            dismiss = { cloudQuery = null }, saved = {
                cloudQuery = null
                message = "已更新" + it.joinToString("、") { item -> item.label }
            })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(file.displayName,fontWeight = FontWeight.Bold)
            Button(onClick = { cloudQuery = "" },modifier = Modifier.fillMaxWidth()) {
                Text("歌词匹配")
            }
            if (message.isNotEmpty()) Text(message,color = Blue)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Field.entries.forEach { f ->
                    FilterChip(field == f,{ field = f; message = "" },{ Text(f.label) })
                }
            }
            Text("${field.label}来源 · ${file.source(field)}",color = Blue)
            if (selected != null || choices.any { it.field == field.key && it.channel != null })
                TextButton(onClick = { choose(null) }) { Text(if (selected != null) "解除手选，恢复自动匹配" else "解除在线匹配") }
            if (field == Field.Cover || field == Field.Lyrics) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        picking = field
                        open.launch(if (field == Field.Cover) arrayOf("image/*") else arrayOf("*/*"))
                    }) {
                        Text(if (field == Field.Cover) "选择本地图片" else "选择 LRC 或文本")
                    }
                    if (field == Field.Lyrics) OutlinedButton(onClick = { paste = true }) { Text("粘贴歌词") }
                }
                CloudAutoSwitch(model)
                if (field == Field.Lyrics) LyricsWebsite(track) { message = it }
                TextButton(onClick = { folder.launch(null) }) { Text("授权歌曲所在目录") }
            } else {
                OutlinedTextField(input,{ input = it },label = { Text("输入${field.label}") },singleLine = true)
                Button(onClick = { choose(SourceRef(input.trim())) },enabled = input.isNotBlank()) { Text("确认修改") }
            }
            HorizontalDivider()
            OutlinedTextField(query,{ query = it },Modifier.fillMaxWidth(),label = { Text("搜索歌名、歌手或版本") })
            val online by app.matches.enabled.collectAsStateWithLifecycle(false)
            val remote by remember(file) {
                app.database.settings().observe("match.${file.trackId}.${file.fileRevision}")
            }.collectAsStateWithLifecycle(null)
            if (field in listOf(Field.Title,Field.Artist,Field.Album) &&
                (file.source(field) == "未知" || file.source(field).contains("待确认"))) {
                if (!online) Text("可在设置中开启 MusicBrainz 联网补缺",color = Muted)
                else {
                    var busy by remember { mutableStateOf(false) }
                    TextButton(enabled = !busy,onClick = {
                        busy = true
                        scope.launch {
                            message = try {
                                val results = app.matchRunner.search(page.id,setOf(field),query.trim())
                                if (results.isEmpty()) "没有可用候选，可更改关键词后重试" else "请核对歌手、版本和时长"
                            } catch (_: Exception) { "暂时无法查询，请稍后重试" }
                            finally { busy = false }
                        }
                    }) { Text(if (busy) "查询中…" else "搜索 MusicBrainz") }
                }
                for (item in Candidate.decode(remote?.valueJson)) {
                    val value = item.value(field) ?: continue
                    TextButton(onClick = { choose(SourceRef(value)) }) {
                        Text(listOfNotNull(item.title,item.artist,item.album,time(item.duration),"选用${field.label}").joinToString(" · "))
                    }
                }
            }
            if (field == Field.Title || field == Field.Artist) {
                for (name in FilenameParser.parse(file.displayName)) {
                    val value = if (field == Field.Title) name.title else name.artist ?: continue
                    TextButton(onClick = { choose(SourceRef(value)) }) { Text("按文件名选择 · $value") }
                }
            }
            Text("本地候选",fontWeight = FontWeight.Bold)
            val candidates = remember(home.ready,home.files,track,field,query) {
                if (field == Field.Lyrics || field == Field.Cover) {
                    localMatches(home.ready,track,query,cover = field == Field.Cover) {
                        home.files[it.trackId]?.source(field) == "内嵌"
                    }
                } else home.ready.filter { t ->
                    listOfNotNull(t.title,t.artist,t.edition,t.album).joinToString(" ").contains(query.trim(),true)
                }.take(20)
            }
            for (t in candidates) {
                val other = home.files[t.trackId] ?: continue
                val value = when (field) {
                    Field.Title -> t.title
                    Field.Artist -> t.artist
                    Field.Album -> t.album
                    Field.Cover,Field.Lyrics -> if (other.source(field) == "内嵌") other.trackId else null
                } ?: continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (field == Field.Cover) Cover(other,Modifier.padding(end = 10.dp).size(56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title)
                        Text(listOfNotNull(t.artist,t.edition,t.album,time(t.durationMs)).joinToString(" · "),color = Muted)
                    }
                    TextButton(onClick = {
                        val ref = SourceRef(value,if (field in listOf(Field.Cover,Field.Lyrics)) "embedded" else "text")
                        if (field != Field.Lyrics) choose(ref)
                        else scope.launch {
                            val timeline = model.lyrics.observe(other).first()
                            if (timeline.lines.isEmpty()) message = "无法读取这首歌的歌词"
                            else draft = LyricDraft(ref,timeline)
                        }
                    }) {
                        Text(if (field == Field.Lyrics) "预览歌词" else "选用${field.label}")
                    }
                }
            }
            if (candidates.isEmpty()) Text("没有匹配的本地歌曲，可直接选择文件或更换关键词。",color = Muted)
        }
    }
}
