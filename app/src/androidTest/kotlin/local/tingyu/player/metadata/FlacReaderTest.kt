package local.tingyu.player.metadata

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.*
import local.tingyu.player.AppContainer
import local.tingyu.player.library.*
import org.junit.Assert.*
import org.junit.Test

internal fun grantedApp(): AppContainer {
    val inst = InstrumentationRegistry.getInstrumentation()
    val app = inst.targetContext.applicationContext as AppContainer
    inst.uiAutomation.grantRuntimePermission(app.packageName, AudioAccess.permission)
    return app
}

class FlacReaderTest {
    @Test fun sixFiles() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val files = app.database.library().observeFiles().first().filterNot { it.displayName.startsWith("Tingyu-") }
        assertEquals(6, files.size)
        for (file in files) {
            val facts = FlacReader(app).read(android.net.Uri.parse(file.uri))
            val track = app.database.library().track(file.trackId)!!
            assertEquals(64,track.contentDigest?.length)
            assertEquals(44100L,file.sampleRate)
            assertTrue((file.bitrate ?: 0) > 0)
            assertEquals(if (file.displayName.endsWith("mp3")) "MP3" else "FLAC",file.format)
            assertEquals(44100L, facts.sampleRate)
            if (file.displayName.endsWith("flac")) assertEquals(16L, facts.bitDepth)
            if (file.bytes == 18159297L) {
                assertEquals("内嵌",file.source(Field.Cover))
                assertEquals("内嵌",file.source(Field.Lyrics))
                assertEquals(216545L,track.durationMs)
                assertNotNull(facts.picture)
                assertTrue(facts.lyrics.orEmpty().contains("["))
                assertEquals("船子", facts.title)
            }
            if (file.bytes == 13307719L) {
                assertEquals("陈奕迅",track.artist)
                assertTrue(track.title.contains("Live"))
                assertEquals("未知",file.source(Field.Lyrics))
                assertNull(facts.picture)
                assertTrue(LocalResolver.resolve(facts.copy(name = file.displayName)).title.contains("Live"))
            }
        }
        assertTrue(runCatching { FlacReader(app).parse("fLaC".byteInputStream()) }.isFailure)
    }
}
