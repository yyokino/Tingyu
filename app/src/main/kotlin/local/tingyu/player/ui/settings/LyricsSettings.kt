@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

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
import local.tingyu.player.lyrics.LockScreenLyrics
import local.tingyu.player.metadata.*
import local.tingyu.player.ui.*

import kotlinx.coroutines.flow.map

data class LyricStyle(val size: Int = 22, val gap: Int = 12, val bold: Boolean = true, val bilingual: Boolean = true) {
    fun encode() = """[$size,$gap,$bold,$bilingual]"""
    companion object {
        fun decode(value: String?): LyricStyle {
            if (value == null) return LyricStyle()
            val parts = value.removePrefix("[").removeSuffix("]").split(",")
            require(parts.size == 4)
            val s = LyricStyle(parts[0].toInt(),parts[1].toInt(),parts[2].toBooleanStrict(),parts[3].toBooleanStrict())
            require(s.size in 14..36 && s.gap in 4..32 && s.encode() == value)
            return s
        }
    }
}

@Composable
fun lyricStyle(model: HomeViewModel) = remember(model) {
    model.app.database.settings().observe("lyrics").map { LyricStyle.decode(it?.valueJson) }
}.collectAsStateWithLifecycle(LyricStyle()).value

@Composable
fun LyricsSettings(model: HomeViewModel) {
    val style = lyricStyle(model)
    val scope = rememberCoroutineScope()
    fun save(s: LyricStyle) {
        scope.launch { model.app.database.settings().put(SettingEntity("lyrics",s.encode(),true)) }
    }
    Text("歌词",fontSize = 22.sp,fontWeight = FontWeight.Bold)
    for (size in listOf(true,false)) {
        val value = if (size) style.size else style.gap
        val range = if (size) 14..36 else 4..32
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (size) "字号  " else "行距  ") + value,Modifier.weight(1f))
            for (delta in listOf(-2,2)) TextButton(enabled = value+delta in range,onClick = {
                save(if (size) style.copy(size = value+delta) else style.copy(gap = value+delta))
            }) { Text(if (delta < 0) "减小" else "增大") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("加粗",Modifier.weight(1f))
        Switch(style.bold,{ save(style.copy(bold = it)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("显示译文",Modifier.weight(1f))
        Switch(style.bilingual,{ save(style.copy(bilingual = it)) })
    }
    val settings = model.app.database.settings()
    val onLockScreen by remember(settings) { LockScreenLyrics.enabled(settings) }
        .collectAsStateWithLifecycle(true)
    SettingSwitch("锁屏歌词", onLockScreen) { enabled ->
        scope.launch { settings.put(SettingEntity(LockScreenLyrics.setting,enabled.toString(),true)) }
    }
    Text("锁屏亮起时，当前歌词会显示在歌手一栏，蓝牙设备也可能同步显示。解锁后恢复歌手。无需悬浮窗权限。",
        color = Muted)
}
