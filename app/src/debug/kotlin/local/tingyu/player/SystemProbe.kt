package local.tingyu.player

import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.net.toUri

data class CapabilityReport(
    val overlayGranted: Boolean,
    val overlayVisible: Boolean,
    val documentGranted: Boolean,
    val systemControls: String,
    val lockLyrics: String,
    val outputs: String,
    val continuity: String,
    val device: String,
) {
    fun summary() = listOf(
        device, "系统控制 · $systemControls", "锁屏歌词 · $lockLyrics",
        "悬浮授权 · ${if (overlayGranted) "有" else "无"}，窗口${if (overlayVisible) "可见" else "关闭"}",
        "附属文件 · ${if (documentGranted) "已保留读取权限" else "未授权"}",
        "可用输出设备类型 · $outputs", "后台连续性 · $continuity",
    ).joinToString("\n")
}

class SystemProbe(private val activity: ComponentActivity) {
    private val manager = activity.getSystemService(WindowManager::class.java)
    private var window: TextView? = null
    private val resolver get() = activity.contentResolver

    fun capture(): CapabilityReport {
        val granted = Settings.canDrawOverlays(activity)
        if (!granted) hide()
        val power = activity.getSystemService(PowerManager::class.java)
        val audio = activity.getSystemService(AudioManager::class.java)
        val config = activity.resources.configuration
        return CapabilityReport(
            granted, window?.isAttachedToWindow == true,
            resolver.persistedUriPermissions.any { it.isReadPermission },
            "请在通知栏、锁屏与耳机分别试按", "待单独观察",
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString { it.type.toString() },
            "待熄屏实测，省电模式 ${power.isPowerSaveMode}，电池优化豁免 " +
                power.isIgnoringBatteryOptimizations(activity.packageName),
            "${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Build.DISPLAY}\n" +
                "${config.locales[0]} · ${config.screenWidthDp}×${config.screenHeightDp} dp · " +
                "${activity.display?.refreshRate?.toInt()} Hz",
        )
    }

    fun authorize(uri: Uri?): String {
        if (uri == null) return "已取消选择，播放不受影响"
        return runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            "已取得读取权限"
        }.getOrElse { "此提供方未授予持久读取权限" }
    }

    fun revoke() {
        resolver.persistedUriPermissions.filter { it.isReadPermission }.forEach {
            resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun toggle() {
        if (window != null) return hide()
        if (!Settings.canDrawOverlays(activity)) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:${activity.packageName}".toUri()))
            return
        }
        val label = TextView(activity).apply {
            text = "听屿 · 悬浮测试　×"
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xdd163b70.toInt())
            setPadding(36, 30, 36, 30)
            setOnClickListener { hide() }
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM; y = 180 }
        manager.addView(label, p)
        window = label
    }

    fun hide() {
        window?.let { if (it.isAttachedToWindow) manager.removeViewImmediate(it) }
        window = null
    }
}
