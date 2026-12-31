package local.tingyu.player.metadata

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.*
import local.tingyu.player.library.*
import local.tingyu.player.db.*
import org.junit.Assert.*
import org.junit.Test

class ChoiceTest {
    @Test fun choiceSurvivesRescan() = runBlocking {
        val app = grantedApp()
        app.scanner.scan(ScanReason.First).last()
        val db = app.database
        val file = db.library().observeFiles().first().first { it.bytes == 18159297L }
        val id = file.trackId
        val choices = app.choices
        choices.choose(id,Field.Title,SourceRef("修正"))
        choices.choose(id,Field.Cover,SourceRef(file.uri,"file"))
        choices.choose(id,Field.Lyrics,SourceRef("甲"))
        db.metadata().offset(LyricPreferenceEntity(id,500))
        app.assets.clear(CacheKind.Lyrics)
        app.scanner.scan(ScanReason.Refresh).last()
        assertEquals("修正", db.library().track(id)?.title)
        assertEquals(3, db.library().locked(id).size)
        choices.choose(id,Field.Lyrics,null)
        choices.choose(id,Field.Title,null)
        assertEquals("船子", db.library().track(id)?.title)
        assertEquals(listOf("cover"), db.library().locked(id))
        assertEquals(500L, db.metadata().offset(id).first())
        assertNull(db.metadata().offset("live").first())
        choices.choose(id,Field.Lyrics,SourceRef("content://missing.provider/gone","file"))
        assertNull(app.metadata.observe(db.metadata().file(id)!!,Field.Lyrics).first())
        assertEquals("船子",db.library().track(id)?.title)
        assertTrue(db.library().locked(id).contains("lyrics"))
        assertTrue(runCatching { choices.choose(id,Field.Title,SourceRef(file.uri,"file")) }.isFailure)
        assertEquals("船子",db.library().track(id)?.title)
    }
}
