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

import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import local.tingyu.player.ui.library.*
import local.tingyu.player.ui.player.*
import local.tingyu.player.ui.settings.SettingsScreen
import local.tingyu.player.ui.theme.LocalAppearance


data class Page(val name: String, val id: String = "", val extra: String = "")

@Composable
fun AppNavigation(model: HomeViewModel) {
    val context = LocalContext.current
    val home by model.state.collectAsStateWithLifecycle()
    val c = model.connection
    val state by c.state.collectAsStateWithLifecycle()
    var lastCancellation by remember(state.sessionId) { mutableLongStateOf(state.timerCancellation) }
    LaunchedEffect(state.timerCancellation) {
        if (state.timerCancellation > lastCancellation) {
            android.widget.Toast.makeText(context, "已切歌，取消本曲结束停止", android.widget.Toast.LENGTH_SHORT).show()
            lastCancellation = state.timerCancellation
        }
    }
    val stack = remember { mutableStateListOf(Page("home")) }
    val open: (Page) -> Unit = { if (it != stack.last()) stack.add(it) }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        model.refresh()
    }
    val grant: () -> Unit = { permission.launch(AudioAccess.permission) }
    val file = home.files[state.queue.firstOrNull { it.id == state.entryId }?.key]
    local.tingyu.player.ui.theme.TingyuTheme(model, file) {
        val motion = LocalAppearance.current.motion
        if (denied) AlertDialog(onDismissRequest = { denied = false }, title = { Text("尚未允许读取音频") },
            text = { Text("你可以继续浏览。若系统不再弹出授权提示，可在应用设置中允许访问音乐和音频。") },
            confirmButton = { TextButton(onClick = {
                denied = false
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
            }) { Text("应用设置") } },
            dismissButton = { TextButton(onClick = { denied = false }) { Text("稍后") } })
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.displayCutoutPadding().navigationBarsPadding().imePadding()) {
                NavDisplay(backStack = stack, onBack = back, modifier = Modifier.weight(1f),
                    transitionSpec = { pageMotion(motion, back = false, vertical = targetState.opensPlayer()) },
                    popTransitionSpec = { pageMotion(motion, back = true, vertical = initialState.opensPlayer()) },
                    predictivePopTransitionSpec = { pageMotion(motion, back = true, vertical = initialState.opensPlayer()) },
                    entryProvider = { page -> NavEntry(page, contentKey = page.toString(),
                        metadata = mapOf(PAGE_NAME to page.name)) {
                        val inset = if (page.name in listOf("home","player")) Modifier else Modifier.statusBarsPadding()
                        Box(Modifier.fillMaxSize().background(Paper).then(inset)) {
                            when (page.name) {
                                "home" -> HomeScreen(model, home, open, grant)
                                "settings" -> SettingsScreen(model, home, grant, back)
                                "library", "search" -> LibraryScreen(model, home, page, open, back)
                                "favorites", "list" -> FavoritesScreen(model, home, page.id.ifEmpty { null }, open, back)
                                "add" -> AddToList(home, page.id, open, back)
                                "edit" -> {
                                    val initial by produceState<PlaylistDraft?>(null, page) {
                                        val draft = if (page.id.isEmpty()) PlaylistDraft() else model.playlists.load(page.id)
                                        value = draft?.let { d ->
                                            if (page.extra.isBlank()) d else d.copy(ids = (d.ids + page.extra).distinct())
                                        }
                                    }
                                    initial?.let { draft -> PlaylistEditor(draft, home.tracks, model.playlists) {
                                        back()
                                        if (stack.last().name == "add") back()
                                    } }
                                }
                                "details" -> TrackDetails(home, page.id, open, back)
                                "comments" -> CommentScreen(model.app.comments,home.byId[page.id],back)
                                "lyrics" -> LyricsScreen(model,home,state,open,back)
                                "match" -> MatchScreen(model,home,page,back)
                                "player" -> PlayerScreen(model, home, state, open, back)
                            }
                        }
                    } })
                state.error?.let { message ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.padding(horizontal = 16.dp).weight(1f), fontSize = 14.sp)
                        TextButton(onClick = { if (!state.connected) c.connect() else model.refresh() }) { Text("重试") }
                    }
                }
                if (stack.last().name !in listOf("player","edit","details","lyrics")) {
                    MiniPlayer(home, state, c) { open(Page("player")) }
                }
            }
        }
    }
}
