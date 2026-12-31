package local.tingyu.player.playback

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata.*
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import local.tingyu.player.AppContainer
import local.tingyu.player.MainActivity
import local.tingyu.player.ProbeActivity
import local.tingyu.player.db.*
import local.tingyu.player.metadata.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SystemMediaTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()
    private val app get() = ui.activity.application as AppContainer

    // 从应用自己的通知获取系统令牌，检查 SystemUI 实际可读取的元数据。
    @Suppress("DEPRECATION")
    private fun notification() = app.getSystemService(NotificationManager::class.java)
        .activeNotifications.map { it.notification }.firstOrNull { it.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }

    @Suppress("DEPRECATION")
    private fun controller(): MediaController {
        await { notification() != null }
        return MediaController(app, notification()!!.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)!!)
    }

    private fun prepare(): List<String> {
        val ids = samples(ui.activity)
        await { ui.activity.status.value.startsWith("本机音频") }
        val c = ui.activity.connection
        ui.runOnIdle { c.play(ids, 0, PlayMode.Ordered) }
        await { c.state.value.isPlaying }
        return ids
    }

    private fun applyFixture(id: String) = runBlocking {
        val bytes = ByteArrayOutputStream()
        Bitmap.createBitmap(1600,1200,Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20,140,200))
            val canvas = android.graphics.Canvas(this)
            val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            ink.color = Color.rgb(255,212,115)
            canvas.drawCircle(1130f,420f,230f,ink)
            ink.color = Color.rgb(36,72,114)
            canvas.drawCircle(540f,1660f,1080f,ink)
            ink.color = Color.rgb(14,43,78)
            canvas.drawCircle(1600f,1920f,1230f,ink)
            compress(Bitmap.CompressFormat.PNG,100,bytes)
            recycle()
        }
        val assets = mapOf(Field.Cover to bytes.toByteArray(),
            Field.Lyrics to "[00:00.00]海风吹过安静的山坡\n[01:00.00]远处亮起一盏灯".toByteArray())
        app.database.metadata().offset(LyricPreferenceEntity(id,0L))
        val draft = CloudDraft(app.database.metadata().file(id)!!,
            CloudSong("1","test","test","test",200000,channel = CloudChannel.KuGou),
            assets,app.database.metadata().choices(id).associateBy { it.field },
            assets.keys.associateWith { 0L },emptySet(),null)
        assertEquals(assets.keys,app.cloud.apply(draft,assets.keys))
    }

    @Test fun mediaCardOpensMainActivityWithoutRestartingPlayback() {
        prepare()
        val system = controller()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            val launch = system.sessionActivity
            assertNotNull("系统媒体会话缺少打开应用的入口", launch)
            if (android.os.Build.VERSION.SDK_INT < 33) assertEquals(launch, notification()?.contentIntent)
            val before = ui.activity.connection.state.value
            launch!!.send()
            val screen = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as? MainActivity
            assertNotNull("点击媒体卡片未打开听屿", screen)
            try {
                await { screen!!.hasWindowFocus() && screen.model.connection.state.value.isPlaying }
                val after = screen!!.model.connection.state.value
                assertEquals(before.sessionId, after.sessionId)
                assertEquals(before.entryId, after.entryId)
                assertTrue(after.positionMs >= before.positionMs)
            } finally { instrumentation.runOnMainSync { screen!!.finish() } }
        } finally {
            instrumentation.removeMonitor(monitor)
            system.transportControls.pause()
        }
    }

    @Test fun pausedSystemSkipsStartBothDirections() {
        prepare()
        val controls = controller().transportControls
        val c = ui.activity.connection
        try {
            controls.pause()
            await { !c.state.value.wantsPlay }
            controls.skipToNext()
            await { c.state.value.title == "Tingyu-660" }
            assertTrue("暂停后系统下一首应开始播放", c.state.value.wantsPlay)
            await { c.state.value.isPlaying && c.state.value.positionMs > 200 }
            controls.pause()
            await { !c.state.value.wantsPlay }
            controls.skipToPrevious()
            await { c.state.value.title == "Tingyu-440" && c.state.value.isPlaying && c.state.value.positionMs > 200 }
        } finally { controls.pause() }
    }

    @Test fun currentCoverUpdatesAndClearsOnSkip() {
        val ids = prepare()
        val system = controller()
        val c = ui.activity.connection
        try {
            applyFixture(ids.first())
            await { system.metadata?.getBitmap(METADATA_KEY_ALBUM_ART)?.let { it.width > it.height } == true }
            val art = system.metadata!!.getBitmap(METADATA_KEY_ALBUM_ART)!!
            assertTrue(art.width in 1..512 && art.height == art.width * 3 / 4)
            assertTrue(Color.blue(art.getPixel(0,0)) in 197..203)
            assertNotNull(system.metadata!!.getBitmap(METADATA_KEY_DISPLAY_ICON))
            await { notification()?.getLargeIcon() != null }
            assertNull(system.metadata!!.getString(METADATA_KEY_DISPLAY_SUBTITLE))
            system.transportControls.skipToNext()
            await { system.metadata?.getString(METADATA_KEY_TITLE) == "Tingyu-660" }
            // 无图曲目回到应用内的方形山景，不沿用上一曲的长方形专辑图。
            await { system.metadata?.getBitmap(METADATA_KEY_ALBUM_ART)?.let { it.width == it.height } == true }
            assertEquals(ids,c.state.value.queue.map { it.key })
        } finally { system.transportControls.pause() }
    }

    // 仅在启用了滑动锁屏的隔离模拟器上运行。
    @Test fun keyguardShowsTimedLineAndRestoresMetadata() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("swipeEmulator") == "true")
        val id = prepare().first()
        val system = controller()
        val context = app
        val lock = context.getSystemService(KeyguardManager::class.java)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(command: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)).use { it.readBytes() }
        fun line() = system.metadata?.getString(METADATA_KEY_DISPLAY_SUBTITLE)
        fun displayed(text: String) = automation.rootInActiveWindow?.takeIf {
            it.packageName == "com.android.systemui"
        }
            ?.findAccessibilityNodeInfosByText(text)?.any { it.isVisibleToUser } == true
        fun capture(name: String) {
            if (InstrumentationRegistry.getArguments().getString("captureMedia") != "true") return
            SystemClock.sleep(1500)
            val shot = requireNotNull(automation.takeScreenshot())
            context.cacheDir.resolve("$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG,100,it) }
            shot.recycle()
        }
        val artist = system.metadata?.getString(METADATA_KEY_ARTIST)
        try {
            applyFixture(id)
            await { system.metadata?.getBitmap(METADATA_KEY_ALBUM_ART)?.let { it.width > it.height } == true }
            shell("input keyevent KEYCODE_SLEEP")
            await { lock.isKeyguardLocked }
            shell("input keyevent KEYCODE_WAKEUP")
            await { line() == "海风吹过安静的山坡" && displayed("海风吹过安静的山坡") }
            capture("keyguard")
            assertEquals("Tingyu-440",system.metadata!!.getString(METADATA_KEY_TITLE))
            system.transportControls.seekTo(57_000)
            await { line() == "远处亮起一盏灯" && displayed("远处亮起一盏灯") }
            system.transportControls.pause()
            system.transportControls.seekTo(65_000)
            await { system.playbackState?.position == 65_000L }
            runBlocking { context.database.metadata().offset(LyricPreferenceEntity(id,-10_000)) }
            await { line() == "海风吹过安静的山坡" }
            fun enable(on: Boolean) = runBlocking {
                context.database.settings().put(SettingEntity("lockLyrics",on.toString(),true))
            }
            enable(false)
            await { line() == null }
            enable(true)
            await { line() == "海风吹过安静的山坡" }
            shell("wm dismiss-keyguard")
            await { !lock.isKeyguardLocked && line() == null }
            assertEquals(artist,system.metadata!!.getString(METADATA_KEY_ARTIST))
            // 先验收锁屏，再展开通知栏，避免面板动画打断锁屏。
            shell("cmd statusbar expand-notifications")
            await { displayed("Tingyu-440") }
            capture("notification")
        } finally {
            system.transportControls.pause()
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            shell("cmd statusbar collapse")
        }
    }
}
