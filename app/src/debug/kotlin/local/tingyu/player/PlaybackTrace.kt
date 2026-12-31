package local.tingyu.player

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import local.tingyu.player.playback.ChannelSample
import local.tingyu.player.playback.PlaybackCoordinator

data class TraceFrame(
    val a: ChannelSample = ChannelSample(),
    val b: ChannelSample? = null,
    val commits: Int = 0,
    val focus: String = "未申请",
    val publishedAt: Long = 0,
    val error: String? = null,
)

class PlaybackTrace {
    val last = MutableStateFlow(TraceFrame())
    private var previous = ""
    private var loggedAt = 0L

    fun record(engine: PlaybackCoordinator, focus: String) {
        val t = SystemClock.elapsedRealtime()
        val frame = TraceFrame(engine.outgoing, engine.incoming, engine.commits, focus, t, engine.error)
        last.value = frame
        val key = "${engine.current?.id}:$focus:${frame.b != null}:${engine.wantsPlay}"
        if (key != previous || t - loggedAt >= if (frame.b == null) 5000 else 250) {
            fun ChannelSample.describe() = "$loadId/$positionMs/$gain/$advancing"
            Log.i("TingyuTrace", "publish=$t A=${frame.a.describe()} B=${frame.b?.describe()} " +
                "index=${engine.index} commits=${frame.commits} focus=$focus")
            loggedAt = t
            previous = key
        }
    }
}
