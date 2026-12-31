package local.tingyu.player.backup

import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import local.tingyu.player.library.memoryDb
import local.tingyu.player.db.*
import local.tingyu.player.history.track
import local.tingyu.player.metadata.grantedApp
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

internal fun id() = UUID.randomUUID().toString()
internal fun fixture(): BackupV1 {
    val t = BackupTrack(id(),"甲",null,null,null,1000,"1".repeat(64))
    return BackupV1(id(),700,listOf(t),listOf(FavoriteEntity(t.id,20)),
        listOf(BackupList(id(),"旅途",listOf(t.id))),
        listOf(PlayEventEntity(id(),t.id,10,510,620,1000,550)),mapOf("lyrics" to "[22,12,false,true]"))
}

class BackupPreviewTest {
    @Test fun readOnlyPreview() = runBlocking {
        val db = memoryDb()
        val app = grantedApp()
        val repo = BackupRepository(app,db)
        val target = File(app.cacheDir,"out.json")
        try {
            val key = id()
            db.library().put(track(key,"甲"))
            db.playlist().add(FavoriteEntity(key,1))
            db.settings().put(SettingEntity("scan","privatepath",true))
            db.metadata().offset(LyricPreferenceEntity(key,123))
            db.history().put(PlayEventEntity(id(),key,100,null,null,200000,1))
            repo.export(Uri.fromFile(target))
            val raw = target.readText()
            assertFalse(raw.contains("privatepath"))
            assertFalse(raw.contains("offset"))
            val before = db.library().observeAll().first()
            val p = repo.preview(Uri.fromFile(target))
            assertEquals(1,p.linked)
            assertEquals(1,p.duplicates)
            assertEquals(before,db.library().observeAll().first())
            assertTrue(db.backup().mappings().isEmpty())
            val b = BackupCodec.decode(raw)
            val invalid = b.copy(events = listOf(b.events.single().copy(startedAt = 500)))
            assertTrue(runCatching { repo.preview(invalid) }.isFailure)
            target.writeText("{")
            assertTrue(runCatching { repo.preview(Uri.fromFile(target)) }.isFailure)
        } finally { target.delete(); db.close() }
    }
}
