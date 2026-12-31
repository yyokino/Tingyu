package local.tingyu.player.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import local.tingyu.player.db.TrackEntity
import local.tingyu.player.library.*

@Composable
fun PlaylistEditor(initial: PlaylistDraft, tracks: List<TrackEntity>, repo: PlaylistRepository, back: () -> Unit) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var conflict by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val names = remember(tracks) { tracks.associateBy { it.trackId } }
    // 保留已移除歌曲在原歌单中的位置，编辑时只交换仍可见的条目。
    val visible = remember(names, draft.ids) { draft.ids.indices.filter { draft.ids[it] in names } }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back, enabled = !saving) { Text("取消") }
            Text(if (initial.revision == null) "新建歌单" else "编辑歌单", Modifier.weight(1f))
            Button(enabled = !saving && !conflict && draft.name.isNotBlank(), onClick = {
                saving = true
                scope.launch {
                    try {
                        when (repo.save(draft, draft.revision)) {
                            SaveResult.Conflict -> conflict = true
                            is SaveResult.Saved -> back()
                        }
                    } catch (_: android.database.SQLException) { failed = true }
                    finally { saving = false }
                }
            }) { Text("保存") }
        }
        OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(),
            label = { Text("歌单名称") }, singleLine = true)
        if (failed) Text("保存失败，请重试", color = MaterialTheme.colorScheme.error)
        if (conflict) TextButton(onClick = {
            scope.launch { repo.load(initial.id)?.let { draft = it; conflict = false } }
        }) { Text("歌单已更新，点此重新加载") }
        LazyColumn {
            item { Text("已选 ${visible.size} 首", Modifier.padding(vertical = 12.dp)) }
            itemsIndexed(visible, key = { _, slot -> draft.ids[slot] }) { index, slot ->
                val id = draft.ids[slot]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(names[id]?.title ?: "暂不可用", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    for (offset in listOf(-1, 1)) TextButton(enabled = index + offset in visible.indices,
                        onClick = {
                            val list = draft.ids.toMutableList()
                            java.util.Collections.swap(list, slot, visible[index + offset])
                            draft = draft.copy(ids = list)
                        }) { Text(if (offset < 0) "上移" else "下移") }
                    TextButton(onClick = { draft = draft.copy(ids = draft.ids - id) }) { Text("移出") }
                }
            }
            item { Text("从曲库添加", Modifier.padding(vertical = 12.dp)) }
            items(tracks.filter { it.state == "ready" && it.trackId !in draft.ids }, key = { "add" + it.trackId }) {
                ListItem(supportingContent = { Text(it.artist ?: "未知歌手") },
                    trailingContent = { Text("添加") }, modifier = Modifier.clickable {
                        draft = draft.copy(ids = draft.ids + it.trackId)
                    }) { Text(it.title) }
            }
        }
    }
}
