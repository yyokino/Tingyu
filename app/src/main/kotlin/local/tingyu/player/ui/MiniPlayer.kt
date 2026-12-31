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



@Composable
fun MiniPlayer(home: HomeState, state: PlaybackState, c: PlaybackConnection, open: () -> Unit) {
    val entry = state.queue.find { it.id == state.entryId } ?: return
    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
        .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = open).semantics { contentDescription = "打开播放页" },
                verticalAlignment = Alignment.CenterVertically) {
                Cover(home.files[entry.key], Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.padding(horizontal = 10.dp)) {
                    Line(home.byId[entry.key]?.title ?: entry.title, Blue)
                    Line(home.byId[entry.key]?.artist ?: entry.artist ?: "未知歌手", Muted, true)
                }
            }
            Toggle(state, c)
            Action(Glyph.Next, "下一首", enabled = state.canNext) { c.send(PlaybackCommand.Next) }
        }
        state.durationMs?.let {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((state.positionMs.toFloat() / it).coerceIn(0f,1f))
                .height(2.dp).background(Blue))
        }
    }
}

@Composable
fun Toggle(state: PlaybackState, c: PlaybackConnection, large: Boolean = false) {
    val pause = state.wantsPlay
    val label = if (pause) "暂停" else "播放"
    IconButton(onClick = { c.send(if (pause) PlaybackCommand.Pause else PlaybackCommand.Resume) },
        modifier = Modifier.size(if (large) 68.dp else 48.dp)
            .background(if (large) Ink else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = label }) {
        Symbol(if (pause) Glyph.Pause else Glyph.Play, if (large) Paper else Ink, if (large) 32.dp else 22.dp)
    }
}
