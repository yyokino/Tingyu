package local.tingyu.player.lyrics

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import local.tingyu.player.db.SettingsDao

/** 桌面用悬浮窗，亮屏且锁定时只更新系统媒体卡片。 */
class LockScreenLyrics(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val lock = context.getSystemService(KeyguardManager::class.java)
    val canDrawDesktop get() = power.isInteractive && !lock.isKeyguardLocked
    val showing get() = power.isInteractive && lock.isKeyguardLocked

    companion object {
        const val setting = "lockLyrics"
        fun enabled(settings: SettingsDao) = settings.observe(setting)
            .map { it?.valueJson != "false" }.distinctUntilChanged()
    }
}
