@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import local.tingyu.player.ui.*

@Composable
fun DesktopLyricsSettings(model: HomeViewModel) {
    val app = model.app
    val overlay = app.overlay
    val s by overlay.settings.collectAsStateWithLifecycle()
    var warning by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        warning = !Settings.canDrawOverlays(app)
        if (!warning) overlay.save(s.copy(enabled = true))
    }
    SettingSwitch("桌面歌词", s.enabled) { enabled ->
        warning = false
        if (!enabled || Settings.canDrawOverlays(app)) overlay.save(s.copy(enabled = enabled))
        else runCatching {
            request.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${app.packageName}".toUri()))
        }.onFailure { warning = true }
    }
    if (warning) Text("未获悬浮窗权限，仍可使用应用内歌词。", color = Muted)
    if (s.enabled) {
        Text("播放后拖动歌词调整位置。锁定后在此解锁。", color = Muted)
        SettingSwitch("锁定位置并允许触摸穿透",s.locked) { overlay.save(s.copy(locked = it)) }
        Adjust("不透明度 ${s.opacity}%",s.opacity,30..100,10) { overlay.save(s.copy(opacity = it)) }
        if (s.locked) Text("锁定时最高不透明度为 75%。",color = Muted)
        val colors = listOf(-1,0xff85cdff.toInt(),0xffffdf93.toInt())
        FlowRow {
            listOf("白色","天蓝","暖黄").forEachIndexed { i,label ->
                TextButton({ overlay.save(s.copy(color = colors[i])) }) {
                    Text(if (s.color == colors[i]) "✓ $label" else label)
                }
            }
            TextButton({ overlay.save(s.copy(x = 24,y = 320)) }) { Text("重置位置") }
        }
    }
}
