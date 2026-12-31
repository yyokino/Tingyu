package local.tingyu.player.db

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import local.tingyu.player.history.track
import local.tingyu.player.library.PlaylistDraft
import local.tingyu.player.library.PlaylistRepository
import org.junit.Assert.*
import org.junit.Test

class MigrationTest {
    @Test fun openPreservesData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "verify-" + java.util.UUID.randomUUID() + ".db"
        fun open() = Room.databaseBuilder(context,TingyuDatabase::class.java,name).build()
        val event = PlayEventEntity("event","a",1,2,3,200000,100000)
        val setting = SettingEntity("audio","{\"seconds\":6}",true)
        try {
            val db = open()
            try {
                for (id in listOf("a","b")) db.library().put(track(id))
                db.playlist().add(FavoriteEntity("a",1))
                PlaylistRepository(db).save(PlaylistDraft("p","排序",listOf("b","a")),null)
                db.history().put(event)
                db.settings().put(setting)
            } finally { db.close() }
            val reopened = open()
            try {
                assertEquals(1, reopened.openHelper.readableDatabase.version)
                assertEquals(listOf("a"),reopened.playlist().favorites().first())
                assertEquals(listOf("b","a"),reopened.playlist().members("p"))
                assertEquals(event,reopened.history().event("event"))
                assertEquals(setting,reopened.settings().observe("audio").first())
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }
}
