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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import kotlin.math.roundToInt


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(state: PlaybackState, c: PlaybackConnection, close: () -> Unit) {
    val items = state.queue
    val at = items.indexOfFirst { it.id == state.entryId }.coerceAtLeast(0)
    val list = rememberLazyListState(at.coerceAtMost((items.size - 5).coerceAtLeast(0)))
    val scope = rememberCoroutineScope()
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = close, sheetState = sheet, containerColor = Paper) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放队列（${items.size}）", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Action(Glyph.Locate, "定位当前歌曲", Blue, enabled = items.isNotEmpty()) {
                scope.launch { list.scrollToItem(at) }
            }
            TextButton(onClick = { c.edit(QueueAction.Clear); close() }) { Text("清空") }
            Action(Glyph.Close, "关闭队列", click = close)
        }
        LazyColumn(state = list,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.73f)) {
            itemsIndexed(items, key = { _, entry -> entry.id }) { index, entry ->
                val active = entry.id == state.entryId
                var dy by remember { mutableFloatStateOf(0f) }
                fun move(offset: Int): Boolean {
                    val target = items[(index + offset).coerceIn(items.indices)]
                    if (target == entry) return false
                    c.edit(QueueAction.Move(entry.id, target.id))
                    return true
                }
                Row(Modifier.fillMaxWidth().height(64.dp).graphicsLayer { translationY = dy }
                    .background(if (active || dy != 0f) MaterialTheme.colorScheme.surfaceContainerHigh else Paper),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).semantics {
                        contentDescription = "拖动排序"
                        customActions = listOf(CustomAccessibilityAction("上移") { move(-1) },
                            CustomAccessibilityAction("下移") { move(1) })
                    }.pointerInput(items, index) {
                        detectDragGestures(onDragEnd = {
                            move((dy / 64.dp.toPx()).roundToInt())
                            dy = 0f
                        }, onDragCancel = { dy = 0f }) { change, delta -> change.consume(); dy += delta.y }
                    }, contentAlignment = Alignment.Center) { Symbol(Glyph.Drag, Muted) }
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable {
                        c.edit(QueueAction.Select(entry.id))
                        c.send(PlaybackCommand.Resume)
                        close()
                    }.semantics { selected = active }) {
                        Line(if (active) "▶ " + entry.title else entry.title, if (active) Blue else Ink)
                        Line(entry.artist ?: "未知歌手", Muted, true)
                    }
                    Action(Glyph.Close, "移除${entry.title}") {
                        c.edit(QueueAction.Remove(entry.id))
                        if (items.size == 1) close()
                    }
                }
            }
        }
    }
}
