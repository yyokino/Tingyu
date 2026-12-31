package local.tingyu.player.playback

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.ProbeActivity
import local.tingyu.player.SystemProbe
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SystemProbeTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()

    @Test fun optionalPermissionDenied() {
        val app = ui.activity
        val ids = samples(app)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Play(ids)) }
        await { app.connection.state.value.isPlaying }
        val before = app.connection.state.value.positionMs
        ui.runOnIdle {
            val report = SystemProbe(app).capture()
            assertFalse(report.overlayGranted)
            assertFalse(report.overlayVisible)
            assertFalse(report.documentGranted)
        }
        await { app.connection.state.value.positionMs > before + 500 }
        assertTrue(app.connection.state.value.isPlaying)
        ui.runOnIdle { app.connection.send(PlaybackCommand.Pause) }
    }
}
