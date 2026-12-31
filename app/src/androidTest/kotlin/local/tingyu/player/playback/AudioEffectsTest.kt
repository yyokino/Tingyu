package local.tingyu.player.playback

import android.media.AudioManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import local.tingyu.player.metadata.grantedApp
import local.tingyu.player.library.ScanReason
import org.junit.Assert.*
import org.junit.Test

class AudioEffectsTest {
    @Test fun defaultsAndReset() {
        val app = grantedApp()
        val session = app.getSystemService(AudioManager::class.java).generateAudioSessionId()
        val effects = AudioEffects(session)
        val s = AudioSettings(eq = true)
        val result = effects.apply(s)
        if (result.enabled) {
            assertTrue(result.centers.isNotEmpty())
            assertTrue(effects.apply(s.copy(custom = true, bands = listOf(-3, 2))).enabled)
        } else assertTrue(result.message.isNotBlank())
        assertFalse(effects.apply(AudioSettings()).enabled)
        assertFalse(effects.attached)
    }
    @Test fun offlineLevel() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val f = app.database.library().observeFiles().first().first { it.bytes == 5731193L }
        val level = app.waveforms.level(f.trackId, f.fileRevision)
        assertTrue(level!!.factor > 0)
        assertTrue(level.peak!! > 0f)
        assertEquals(level, app.waveforms.level(f.trackId, f.fileRevision))
    }
}
