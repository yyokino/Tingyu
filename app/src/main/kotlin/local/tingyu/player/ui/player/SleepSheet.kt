@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.player

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import local.tingyu.player.playback.*
import local.tingyu.player.ui.time

@Composable
fun SleepSheet(state: PlaybackState, connection: PlaybackConnection, close: () -> Unit) {
    var minutes by remember { mutableStateOf("30") }
    val duration = minutes.toLongOrNull()?.takeIf { it in 1..1440 }
    val remaining by produceState(0L, state.deadline) {
        val end = state.deadline ?: return@produceState
        do {
            value = (end - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            delay(500)
        } while (value > 0)
    }
    fun send(command: PlaybackCommand) {
        connection.send(command)
        close()
    }
    AlertDialog(onDismissRequest = close, title = { Text("定时关闭") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(when {
                state.stopAtEnd -> "本曲结束后停止 · 切歌自动取消"
                state.deadline != null -> "剩余 " + time(remaining + 999)
                else -> "暂停期间继续计时"
            })
            OutlinedTextField(minutes, { if (it.length <= 4 && it.all(Char::isDigit)) minutes = it },
                label = { Text("分钟（1～1440）") }, singleLine = true, isError = duration == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            TextButton({ send(PlaybackCommand.StopAtEnd(true)) }) { Text("本曲结束后停止") }
            if (state.stopAtEnd || state.deadline != null)
                TextButton({ send(PlaybackCommand.Sleep(null)) }) { Text("取消定时") }
        }
    }, confirmButton = {
        TextButton({ duration?.let { send(PlaybackCommand.Sleep(it * 60_000L)) } }, enabled = duration != null) {
            Text("开始倒计时")
        }
    }, dismissButton = { TextButton(close) { Text("返回") } })
}
