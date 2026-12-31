@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.tingyu.player.lyrics.*
import local.tingyu.player.ui.*

private const val ENABLED = "jyutping.enabled"
private enum class Language(val label: String) {
    Auto("自动识别"), Cantonese("粤语"), Other("非粤语")
}

@Composable
internal fun lyricsHeader(
    model: HomeViewModel, trackId: String, title: String, filename: String?,
    album: String?, folder: String?, lyrics: LyricsTimeline?, back: () -> Unit, match: () -> Unit
): List<String?>? {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        Top("歌词", back) { TextButton(onClick = match) { Text("纠错") } }
        return null
    }
    val settings = model.app.database.settings()
    val setting = "jyutping.language.$trackId"
    val override by remember(setting) { settings.observe(setting) }.collectAsStateWithLifecycle(null)
    val enabled by remember(settings) { settings.observe(ENABLED) }.collectAsStateWithLifecycle(null)
    val language = Language.entries.find { it.name == override?.valueJson } ?: Language.Auto
    var detected by remember(lyrics, title, filename, album, folder) { mutableStateOf(false) }
    LaunchedEffect(lyrics, title, filename, album, folder) {
        detected = withContext(Dispatchers.Default) { isCantonese(title, filename, lyrics, album, folder) }
    }
    val available = language == Language.Cantonese || (language == Language.Auto && detected)
    val on = available && enabled?.valueJson == "true"
    var expanded by remember(trackId) { mutableStateOf(false) }
    // 原文被替换时，即使时间和行数都相同，也立即丢弃上一次的结果。
    var result by remember(lyrics, on) { mutableStateOf<List<String?>?>(null) }
    var failed by remember(lyrics, on) { mutableStateOf(false) }
    LaunchedEffect(lyrics, on) {
        if (on) try {
            result = model.readings(lyrics)
        } catch (_: java.io.IOException) {
            failed = true
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Action(Glyph.Back, "返回", click = back)
        Text("歌词", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1)
        Box {
            TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("语种")
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                Text("本曲语种", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Muted)
                for (choice in Language.entries) {
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        modifier = Modifier.semantics { selected = choice == language },
                        trailingIcon = { if (choice == language) Text("✓", color = Blue) },
                        onClick = {
                            model.setPronunciation(setting, choice.name)
                            expanded = false
                        }
                    )
                }
            }
        }
        if (available) {
            TextButton(
                onClick = { model.setPronunciation(ENABLED, (!on).toString()) },
                modifier = Modifier.semantics {
                    selected = on
                    stateDescription = if (on) "已开启" else "已关闭"
                },
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (on) Blue.copy(alpha = .13f) else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (on) Blue else Muted)
            ) { Text("音译", fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) }
        }
        TextButton(onClick = match, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("纠错") }
    }
    if (failed) Text("无法读取粤拼词表，请关闭音译后重试", color = Muted)
    else if (on && result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    return result
}
