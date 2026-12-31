@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import local.tingyu.player.db.SettingEntity
import local.tingyu.player.playback.*
import local.tingyu.player.ui.*

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = update),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
internal fun Adjust(label: String, value: Int, range: IntRange, step: Int = 1, update: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        for (delta in listOf(-step, step)) {
            TextButton({ update(value + delta) }, enabled = value + delta in range) {
                Text(if (delta < 0) "减小" else "增大")
            }
        }
    }
}

@Composable
fun PlaybackSettings(model: HomeViewModel) {
    val dao = model.app.database.settings()
    val scope = rememberCoroutineScope()
    val s by remember { dao.observe("audio").map { AudioSettings.decode(it?.valueJson) } }
        .collectAsStateWithLifecycle(AudioSettings())
    val support by model.app.audioSupport.collectAsStateWithLifecycle()
    val status by model.app.audioStatus.collectAsStateWithLifecycle()
    fun save(value: AudioSettings) {
        scope.launch { dao.put(SettingEntity("audio", value.encode(), true)) }
    }
    Text("播放与音质", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    SettingSwitch("无缝播放", s.gapless) { save(s.copy(gapless = it)) }
    SettingSwitch("跨曲交叠", s.seconds > 0) { save(s.copy(seconds = if (it) 6 else 0)) }
    if (s.seconds > 0) {
        Adjust("交叠 ${s.seconds} 秒", s.seconds, 1..10) { save(s.copy(seconds = it)) }
        Text("交叠优先于无缝，短曲会自动缩短窗口。", color = Muted)
    }
    SettingSwitch("音量均衡", s.normalize) { save(s.copy(normalize = it)) }
    if (s.normalize) Text("优先使用 ReplayGain，缺少标签时离线估算。只降低音量。", color = Muted)
    if (status.isNotEmpty()) Text(status, color = Muted)
    SettingSwitch("系统均衡器", s.eq) { save(s.copy(eq = it)) }
    if (s.eq) {
        Text(support.message, color = Muted)
        if (support.enabled) {
            if (support.presets.isNotEmpty()) {
                SettingSwitch("自定义频段", s.custom) { save(s.copy(custom = it)) }
            }
            if (!s.custom && support.presets.isNotEmpty()) {
                val preset = s.preset.coerceIn(support.presets.indices)
                Adjust(support.presets[preset], preset, support.presets.indices) { save(s.copy(preset = it)) }
            } else {
                val bands = List(support.centers.size) { (s.bands.getOrNull(it) ?: 0).coerceIn(support.minDb,support.maxDb) }
                support.centers.forEachIndexed { i, hz ->
                    Adjust("$hz Hz · ${bands[i]} dB", bands[i], support.minDb..support.maxDb) { db ->
                        save(s.copy(bands = bands.toMutableList().apply { set(i, db) }))
                    }
                }
            }
        }
    }
    TextButton({ save(AudioSettings()) }) { Text("恢复默认音效") }
}
