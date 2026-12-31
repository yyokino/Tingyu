@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import local.tingyu.player.db.SettingEntity
import local.tingyu.player.ui.*
import local.tingyu.player.ui.theme.*

@Composable
private fun Choices(items: List<String>, index: Int, update: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, label ->
            FilterChip(selected = i == index,onClick = { update(i) },label = { Text(label) },
                leadingIcon = if (i == index) ({ Text("✓") }) else null, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
fun AppearanceSettings(model: HomeViewModel) {
    val s = LocalAppearance.current
    val scope = rememberCoroutineScope()
    fun save(value: Appearance) {
        scope.launch { model.app.database.settings().put(SettingEntity("appearance",value.encode(),true)) }
    }
    Text("外观", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Choices(listOf("浅色","深色","跟随系统"),s.mode) { save(s.copy(mode = it)) }
    Text("强调色")
    Choices(listOf("晴空蓝","封面取色","自定义"),s.accent) { save(s.copy(accent = it)) }
    if (s.accent == 2) {
        var hex by remember(s.custom) { mutableStateOf("%06X".format(s.custom and 0xffffff)) }
        val value = hex.toIntOrNull(16)?.takeIf { hex.length == 6 }
        OutlinedTextField(hex,{ if (it.length <= 6 && it.all { c -> c.digitToIntOrNull(16) != null }) hex = it },
            label = { Text("六位颜色值 RRGGBB") },singleLine = true)
        TextButton({ if (value != null) save(s.copy(custom = value or 0xff000000.toInt())) },
            enabled = value != null) { Text("应用颜色") }
    }
    if (s.accent != 0) Text("缺少封面或对比度不足时自动使用晴空蓝。",color = Muted)
    Text("播放背景")
    Choices(listOf("渐变","封面模糊"),if (s.blur) 1 else 0) { save(s.copy(blur = it == 1)) }
    Text("动画")
    Choices(listOf("关闭","轻柔","标准"),s.motion) { save(s.copy(motion = it)) }
    SettingSwitch("沉浸式全屏",s.fullscreen) { save(s.copy(fullscreen = it)) }
    TextButton({ save(Appearance()) }) { Text("恢复默认外观") }
}
