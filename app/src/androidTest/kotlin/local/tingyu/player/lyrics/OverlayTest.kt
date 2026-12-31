package local.tingyu.player.lyrics

import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import local.tingyu.player.AppContainer
import local.tingyu.player.ProbeActivity
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OverlayTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()
    @Test fun revokeWhilePlaying() {
        val activity = ui.activity
        val app = activity.application as AppContainer
        val c = activity.connection
        val ids = samples(activity)
        val overlay = app.overlay
        fun permission(mode: String) {
            val command = "appops set ${app.packageName} SYSTEM_ALERT_WINDOW $mode"
            val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
        assertFalse(Settings.canDrawOverlays(app))
        assertFalse(overlay.windowAttached)
        ui.runOnIdle { c.send(PlaybackCommand.Play(ids)) }
        await { c.state.value.isPlaying }
        try {
            permission("allow")
            await { Settings.canDrawOverlays(app) }
            assertFalse(overlay.windowAttached)
            ui.runOnIdle { overlay.save(OverlaySettings(enabled = true, y = 200)) }
            await { overlay.windowAttached }
            ui.runOnIdle { overlay.move(120,350) }
            await { overlay.settings.value.y == 350 }
            ui.runOnIdle { overlay.save(overlay.settings.value.copy(locked = true)) }
            await { overlay.settings.value.locked }
            ui.runOnIdle { overlay.move(0,100) }
            assertEquals(350,overlay.settings.value.y)
            ui.runOnIdle { overlay.save(overlay.settings.value.copy(locked = false)) }
            await { !overlay.settings.value.locked }
            val before = c.state.value.positionMs
            permission("deny")
            await { !overlay.windowAttached && !overlay.settings.value.enabled }
            await { c.state.value.positionMs > before + 400 }
            assertTrue(c.state.value.isPlaying)
        } finally {
            permission("default")
            ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        }
    }
}
