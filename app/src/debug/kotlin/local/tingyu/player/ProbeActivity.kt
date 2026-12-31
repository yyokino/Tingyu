package local.tingyu.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.tingyu.player.library.AudioAccess
import local.tingyu.player.library.MediaRow
import local.tingyu.player.library.ScanReason
import kotlinx.coroutines.flow.first
import local.tingyu.player.playback.PlaybackConnection

@UnstableApi
class ProbeActivity : ComponentActivity() {
    private val app get() = application as AppContainer
    val connection by lazy { PlaybackConnection(applicationContext) }
    val trace = PlaybackTrace()
    val rows = MutableStateFlow<List<MediaRow>>(emptyList())
    val status = MutableStateFlow("")
    val system by lazy { SystemProbe(this) }
    private var scan: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ProbeScreen(this) }
    }

    override fun onStart() {
        super.onStart()
        app.observer = trace::record
        connection.connect()
        if (rows.value.isEmpty() || !AudioAccess.granted(this)) refresh()
    }

    fun refresh() {
        scan?.cancel()
        rows.value = emptyList()
        if (!AudioAccess.granted(this)) {
            status.value = "允许读取本机音频后，即可离线点播。"
            return
        }
        status.value = "正在读取本机音频…"
        scan = lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.scanner.scan(ScanReason.Refresh).collect {
                        rows.value = app.catalog.first().values.sortedBy { row -> row.id }
                    }
                }
                status.value = if (rows.value.isEmpty()) "未发现音频，请添加到音乐目录后刷新。"
                    else "本机音频 · ${rows.value.size} 首"
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                rows.value = emptyList()
                status.value = "读取权限已撤销，请重新授权。"
            } catch (_: Exception) {
                status.value = "媒体库暂不可用，请刷新重试。"
            }
        }
    }

    override fun onStop() {
        connection.disconnect()
        super.onStop()
    }

    override fun onDestroy() {
        if (app.observer == trace::record) app.observer = null
        system.hide()
        super.onDestroy()
    }
}
