package local.tingyu.player.db

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class SchemaTest {
    @Test fun createsV1() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.inMemoryDatabaseBuilder(context, TingyuDatabase::class.java).build()
        try {
            val db = room.openHelper.writableDatabase
            val tables = db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
                    "AND name NOT IN ('room_master_table','android_metadata')"
            ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }
            assertEquals(16, tables.size)
            assertEquals(1, db.version)
            db.execSQL("INSERT INTO track(track_id,title,sort_key,state) VALUES " +
                "('t','A','a','ready'),('u','B','b','ready')")
            fun bind(id: String) = db.execSQL(
                "INSERT INTO media_file(track_id,volume,media_id,uri,display_name,bytes,generation,file_revision) " +
                    "VALUES (?, 'v', 1, 'content://media/v/audio/media/1', 'a.flac', 1, 1, 1)", arrayOf(id)
            )
            bind("t")
            assertThrows(SQLiteConstraintException::class.java) { bind("u") }
            db.execSQL("INSERT INTO queue_entry VALUES ('e1','t',0,0),('e2','t',1,1)")
            assertThrows(SQLiteConstraintException::class.java) {
                db.execSQL("INSERT INTO queue_entry VALUES ('e3','unknown',2,2)")
            }
            db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        } finally {
            room.close()
        }
    }
}
