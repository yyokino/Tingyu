package local.tingyu.player.library

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Audio.Media
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.AppContainer
import local.tingyu.player.MainActivity
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class ScaleTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun playFirstBatchWhileScanning() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("largeLibrary") == "true")
        assumeTrue(Build.HARDWARE == "ranchu")
        val app = ui.activity.application as AppContainer
        val connection = ui.activity.model.connection
        val resolver = app.contentResolver
        val created = mutableListOf<Uri>()
        val prefix = "Scale-${UUID.randomUUID()}"
        // 独立、无声、4 秒的 PCM 测试副本，不复制设备音乐。
        val pcm = ByteBuffer.allocate(32044).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(32036).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(8000).putInt(8000).putShort(1).putShort(8)
            .put("data".toByteArray()).putInt(32000).put(ByteArray(32000) { -128 }).array()
        try {
            repeat(296) { n ->
                val uri = checkNotNull(resolver.insert(Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(Media.DISPLAY_NAME, "$prefix-$n.wav")
                    put(Media.MIME_TYPE, "audio/wav")
                    put(Media.RELATIVE_PATH, "Music/")
                    put(Media.IS_PENDING, 1)
                }))
                created += uri
                checkNotNull(resolver.openOutputStream(uri)).use { it.write(pcm) }
                resolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
            }
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, AudioAccess.permission)
            await { connection.state.value.connected }
            var started = false
            val result = app.scanner.scan(ScanReason.First).onEach { p ->
                if (!started && p.processed == 32) {
                    val keys = app.catalog.first().keys.toList()
                    assertEquals(32, keys.size)
                    val target = app.catalog.first().values.first { it.filename == "Tingyu-440.flac" }
                    withContext(Dispatchers.Main) { connection.play(keys, keys.indexOf(target.key), PlayMode.Ordered) }
                    await { connection.state.value.isPlaying }
                    assertEquals("Tingyu-440", connection.state.value.title)
                    started = true
                }
            }.last()
            assertTrue(started)
            assertEquals(ScanStatus.Ready, result.status)
            assertTrue(app.database.library().countReady() >= 300)
            val first = app.database.library().observeReady().first()
            withContext(Dispatchers.Main) {
                connection.play(first.map { it.trackId }, first.indexOfFirst { it.title == "Tingyu-440" }, PlayMode.Shuffle)
            }
            await { connection.state.value.let { it.queue.size == first.size && it.isPlaying } }
            assertEquals(PlayMode.Shuffle, connection.state.value.mode)
            app.scanner.scan(ScanReason.Startup).last()
            assertEquals(first, app.database.library().observeReady().first())
        } finally {
            withContext(Dispatchers.Main) { connection.send(PlaybackCommand.Pause) }
            created.forEach { resolver.delete(it, null, null) }
        }
    }

    @Test fun malformedFlacStopsInRepeatMode() = runBlocking {
        assumeTrue(Build.HARDWARE == "ranchu")
        val app = ui.activity.application as AppContainer
        val connection = ui.activity.model.connection
        val resolver = app.contentResolver
        val name = "Malformed-${UUID.randomUUID()}.flac"
        val uri = checkNotNull(resolver.insert(Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(Media.DISPLAY_NAME, name)
            put(Media.MIME_TYPE, "audio/flac")
            put(Media.RELATIVE_PATH, "Music/")
            put(Media.IS_PENDING, 1)
        }))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use {
                it.write("fLaC".toByteArray())
                it.write(ByteArray(2048) { -1 })
            }
            resolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, AudioAccess.permission)
            await { connection.state.value.connected }
            app.scanner.setFilter(ScanFilter(musicOnly = false))
            app.scanner.scan(ScanReason.First).last()
            val key = app.catalog.first().values.single { it.filename == name }.key
            withContext(Dispatchers.Main) { connection.play(listOf(key), 0, PlayMode.One) }
            await { connection.state.value.let { it.entryId != null && !it.wantsPlay && it.error != null } }
            assertFalse(connection.state.value.isPlaying)
            assertTrue(app.database.history().recent().first().isEmpty())
        } finally {
            resolver.delete(uri, null, null)
        }
        Unit
    }
}
