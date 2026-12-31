package local.tingyu.player.playback

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import local.tingyu.player.ProbeActivity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TransitionIntegrationTest {
    @get:Rule val ui = createAndroidComposeRule<ProbeActivity>()
    @Test fun preferencesDriveBothChannelsAndReset() {
        val activity = ui.activity
        val app = activity.application as local.tingyu.player.AppContainer
        val ids = samples(activity)
        val c = activity.connection
        fun save(s: AudioSettings) = kotlinx.coroutines.runBlocking {
            app.database.settings().put(local.tingyu.player.db.SettingEntity("audio",s.encode(),true))
        }
        save(AudioSettings(seconds = 6,eq = true,custom = true,bands = listOf(3)))
        ui.runOnIdle { c.play(ids,0,PlayMode.Ordered) }
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Seek(192_000)) }
        await { activity.trace.last.value.let { it.b?.advancing == true && it.b.positionMs > 750 } }
        val overlap = activity.trace.last.value
        val support = app.audioSupport.value
        val total = overlap.a.gain + overlap.b!!.gain
        if (support.enabled) assertTrue(total in .65f.. .80f)
        else assertTrue(support.message.isNotEmpty())
        assertTrue(overlap.a.gain > 0 && overlap.b.gain > 0)
        save(AudioSettings())
        await { activity.trace.last.value.let { it.b == null && it.a.gain == 1f } }
        assertFalse(app.audioSupport.value.enabled)
        assertTrue(c.state.value.isPlaying)
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
    }

    @Test fun timerSurvivesPauseAndReconnect() {
        val app = ui.activity
        val ids = samples(app)
        val c = app.connection
        ui.runOnIdle { c.send(PlaybackCommand.Play(ids)) }
        await { c.state.value.isPlaying }
        ui.runOnIdle {
            c.send(PlaybackCommand.Pause)
            c.send(PlaybackCommand.Sleep(4000))
        }
        await { c.state.value.deadline != null && !c.state.value.wantsPlay }
        ui.activityRule.scenario.recreate()
        val second = ui.activity.connection
        await { second.state.value.deadline != null }
        await { second.state.value.deadline == null }
        assertFalse(second.state.value.wantsPlay)
        assertEquals(2, second.state.value.queue.size)
        ui.runOnIdle { second.send(PlaybackCommand.StopAtEnd(true)) }
        await { second.state.value.stopAtEnd }
        ui.runOnIdle { second.send(PlaybackCommand.Next) }
        await { !second.state.value.stopAtEnd }
        assertFalse(second.state.value.isPlaying)
    }
}
