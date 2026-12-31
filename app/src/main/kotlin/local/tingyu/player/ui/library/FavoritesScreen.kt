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


@Composable
fun FavoritesScreen(model: HomeViewModel, home: HomeState, id: String?, open: (Page) -> Unit, back: () -> Unit) {
    val list = home.lists.find { it.playlistId == id }
    val ids = if (id == null) home.favorites else home.members[id].orEmpty()
    val tracks = ids.mapNotNull(home.byId::get)
    val scroll = rememberLazyListState()
    Column {
        Top(list?.name ?: "我的收藏", back, if (id != null && home.currentTrackId != null) 110.dp else 54.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LocateSong(home, tracks, scroll, open)
                if (id != null) TextButton(onClick = { open(Page("edit", id)) }) { Text("编辑") }
            }
        }
        val first = tracks.firstOrNull { it.state == "ready" }
        if (tracks.isEmpty()) Hint(if (id == null) "点歌曲旁的爱心即可收藏" else "歌单还是空的，点编辑添加歌曲")
        else {
            TextButton(onClick = { first?.let { model.play(tracks, it.trackId) } }, enabled = first != null,
                modifier = Modifier.padding(start = 12.dp)) { Text("播放全部") }
            Songs(model, home, tracks, open, scroll)
        }
    }
}

@Composable
fun AddToList(home: HomeState, id: String, open: (Page) -> Unit, back: () -> Unit) {
    Column {
        Top("加入歌单", back)
        TextButton(onClick = { open(Page("edit", extra = id)) }) { Text("新建歌单") }
        LazyColumn {
            items(home.lists, key = { it.playlistId }) { list ->
                TextButton(onClick = { open(Page("edit", list.playlistId, id)) }) { Text(list.name) }
            }
        }
    }
}
