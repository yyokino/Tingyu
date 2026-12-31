package local.tingyu.player.metadata

import android.content.Context
import androidx.room.withTransaction
import androidx.work.*
import kotlinx.coroutines.flow.map
import local.tingyu.player.db.*
import java.util.UUID
import java.util.concurrent.TimeUnit

class MatchScheduler(context: Context,private val db: TingyuDatabase) {
    private val manager by lazy { WorkManager.getInstance(context) }
    val enabled = db.settings().observe("online").map { it?.valueJson == "true" }
    suspend fun toggle(value: Boolean) {
        db.withTransaction {
            db.settings().put(SettingEntity("online",value.toString(),true))
            db.settings().put(SettingEntity("onlineEpoch",UUID.randomUUID().toString(),false))
        }
        if (!value) manager.cancelAllWorkByTag("metadata")
    }
    suspend fun enqueue(trackId: String,fields: Set<Field>) {
        if (db.cache().setting("online") != "true") return
        val file = db.metadata().file(trackId) ?: return
        val track = db.library().track(trackId) ?: return
        val missing = fields.filter { when (it) {
            Field.Artist -> track.artist == null
            Field.Album -> track.album == null
            Field.Title -> file.source(it).contains("待确认")
            else -> false
        } }
        if (missing.isEmpty() || db.cache().setting("match.$trackId.${file.fileRevision}") != null) return
        val work = OneTimeWorkRequestBuilder<MatchWorker>().addTag("metadata")
            .setInputData(workDataOf("track" to trackId,"fields" to missing.map { it.name }.toTypedArray(),
                "generation" to db.cache().setting("onlineEpoch")))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        manager.enqueueUniqueWork("metadata.$trackId",ExistingWorkPolicy.KEEP,work)
    }
}
