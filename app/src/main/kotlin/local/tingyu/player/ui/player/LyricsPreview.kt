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

import androidx.compose.ui.text.style.TextOverflow
import local.tingyu.player.lyrics.*
import local.tingyu.player.ui.settings.lyricStyle

@Composable
internal fun timeline(model: HomeViewModel, file: MediaFileEntity?): LyricsTimeline? {
    if (file == null) return LyricsTimeline(emptyList())
    return remember(file) { model.lyrics.observe(file) }.collectAsStateWithLifecycle(null).value
}

@Composable
internal fun LyricsPreview(model: HomeViewModel,file: MediaFileEntity?,position: Long,open: () -> Unit) {
    val lyrics = timeline(model,file)
    val style = lyricStyle(model)
    val offset by remember(file) { model.lyrics.offset(file?.trackId.orEmpty()) }.collectAsStateWithLifecycle(0L)
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp,Alignment.CenterVertically)) {
        if (lyrics == null || lyrics.lines.isEmpty()) {
            Text(if (lyrics == null) "正在读取歌词…" else "暂无歌词 · 点击搜索",color = Blue,
                modifier = Modifier.padding(vertical = 16.dp))
        } else {
            val current = lyrics.frame(position,offset).index
            val at = if (lyrics.timed) current else 1
            for (i in at-1..at+1) {
                val line = lyrics.lines.getOrNull(i)
                val active = current == i && lyrics.timed && line != null
                Text(line?.text ?: " ", maxLines = 1,overflow = TextOverflow.Ellipsis,
                    color = if (active) Blue else Muted,
                    fontWeight = if (active && style.bold) FontWeight.Bold else FontWeight.Normal,
                    fontSize = (if (active) style.size.coerceAtMost(24) else 15).sp)
            }
        }
    }
}
