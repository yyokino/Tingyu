package local.tingyu.player.metadata

import android.content.Context
import androidx.work.*
import local.tingyu.player.AppContainer
import java.io.IOException
import kotlinx.coroutines.CancellationException

class MatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val db = (applicationContext as AppContainer).database
        if (db.cache().setting("onlineEpoch") != inputData.getString("generation")) return Result.success()
        val id = inputData.getString("track") ?: return Result.failure()
        val fields = inputData.getNullableStringArray("fields")?.filterNotNull()?.map { Field.valueOf(it) }?.toSet()
            ?: return Result.failure()
        return try {
            (applicationContext as AppContainer).matchRunner.search(id,fields)
            Result.success()
        } catch (_: IOException) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Result.failure() }
    }
}
