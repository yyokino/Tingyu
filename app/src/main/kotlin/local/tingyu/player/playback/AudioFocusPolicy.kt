package local.tingyu.player.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat

internal class AudioFocusPolicy(
    private val context: Context,
    private val dispatch: (PlaybackEvent) -> Unit,
) : BroadcastReceiver() {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var held = false
    private var interruptedOutputs: Set<Int>? = null
    private fun outputs() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.id }.toSet()
    var status = "未申请"
        private set
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    val safe = held && interruptedOutputs == outputs()
                    interruptedOutputs = null
                    status = if (safe) "恢复" else "输出设备已变化"
                    if (held) dispatch(if (safe) PlaybackEvent.ResumeFocus else PlaybackEvent.Pause)
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    status = "失焦"
                    dispatch(PlaybackEvent.Pause)
                }
                else -> {
                    if (interruptedOutputs == null) interruptedOutputs = outputs()
                    status = "暂时失焦"
                    dispatch(PlaybackEvent.Interrupt)
                }
            }
        }.build()

    fun acquire(): Boolean {
        if (held) return interruptedOutputs == null
        held = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        status = if (held) "已获得" else "申请被拒绝"
        if (held) ContextCompat.registerReceiver(context, this,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
        return held
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
            status = "耳机断开"
            dispatch(PlaybackEvent.Pause)
        }
    }

    fun abandon() {
        if (!held) return
        held = false
        interruptedOutputs = null
        context.unregisterReceiver(this)
        audio.abandonAudioFocusRequest(request)
        if (status == "已获得" || status == "恢复") status = "已释放"
    }
}
