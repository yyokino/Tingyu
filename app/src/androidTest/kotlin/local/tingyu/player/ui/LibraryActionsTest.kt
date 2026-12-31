package local.tingyu.player.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import local.tingyu.player.MainActivity
import local.tingyu.player.history.track
import local.tingyu.player.library.ScanStatus
import local.tingyu.player.library.PlaylistDraft
import local.tingyu.player.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LibraryActionsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun prepare(): HomeViewModel {
        val model = ui.activity.model
        grant(ui.activity)
        await { model.state.value.scan.status == ScanStatus.Ready }
        return model
    }

    private fun row(title: String) = hasText(title) and hasAnyAncestor(hasScrollToIndexAction())

    private fun search(title: String) {
        ui.onNodeWithContentDescription("搜索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(title)
        ui.waitUntil(10000) { ui.onAllNodes(row(title)).fetchSemanticsNodes().size == 1 }
    }

    @Test fun addedFirstAndLocatePausedSongOffScreen() {
        val model = prepare()
        val chosen = model.state.value.ready.first { it.title == "Tingyu-440" }
        val c = model.connection
        ui.runOnIdle { model.play(listOf(chosen), chosen.trackId) }
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        await { !c.state.value.wantsPlay }
        val current = c.state.value.entryId
        runBlocking {
            val now = System.currentTimeMillis()
            repeat(35) { i -> model.app.database.library().put(track("new-$i").copy(firstAddedAt = now + i)) }
        }
        ui.onNodeWithText("全部音乐").performClick()
        ui.onNodeWithText("最近添加").assertIsSelected()
        assertTrue(ui.onNodeWithText("最近添加").fetchSemanticsNode().positionInRoot.x <
            ui.onNodeWithText("单曲").fetchSemanticsNode().positionInRoot.x)
        ui.waitUntil(10000) { ui.onAllNodes(row("new-34")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(row(chosen.title)).assertDoesNotExist()
        ui.onNodeWithContentDescription("定位当前歌曲").performClick()
        ui.onNode(row(chosen.title)).assertIsDisplayed().assertIsSelected()
        assertEquals(current, c.state.value.entryId)
        assertFalse(c.state.value.wantsPlay)
    }

    @Test fun searchTakesFocusOnEntry() {
        prepare()
        ui.onNodeWithContentDescription("搜索").performClick()
        ui.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test fun hiddenTrackStaysOutOfPlaylistEditorAndReturnsInOriginalPlace() {
        val model = prepare()
        val tracks = model.state.value.ready.take(3)
        val ids = tracks.map { it.trackId }
        val draft = PlaylistDraft(name = "通勤", ids = ids)
        runBlocking {
            model.playlists.save(draft, null)
            model.playlists.setFavorite(ids[1], true)
            model.library.remove(ids[1])
        }
        await { model.state.value.members[draft.id]?.size == 2 }
        assertFalse(ids[1] in model.state.value.favorites)
        ui.onNodeWithText("通勤").performScrollTo().performClick()
        ui.onNodeWithText("编辑").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("保存").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("已选 2 首").assertExists()
        ui.onNodeWithText("暂不可用").assertDoesNotExist()
        ui.onNodeWithText("保存").performClick()
        await { model.state.value.lists.single().revision == 2L }
        runBlocking { model.library.restore(ids[1]) }
        await { model.state.value.members[draft.id] == ids && ids[1] in model.state.value.favorites }
    }

    @Test fun locateFromUnrelatedSearchAndQueueUsesCurrentEntry() {
        val model = prepare()
        val c = model.connection
        val song = model.state.value.ready.first { it.title == "Tingyu-440" }
        val other = model.state.value.ready.first { it.title == "Tingyu-660" }
        ui.runOnIdle { c.play(List(24) { other.trackId } + song.trackId, 24, PlayMode.Ordered) }
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        await { !c.state.value.wantsPlay }
        search(other.title)
        ui.onNodeWithContentDescription("定位当前歌曲").performClick()
        ui.waitUntil(10000) { ui.onAllNodes(row(song.title)).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(row(song.title)).assertIsDisplayed().assertIsSelected()
        ui.onNodeWithContentDescription("打开播放页").performClick()
        ui.onNodeWithContentDescription("播放队列").performClick()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ui.onNodeWithText("▶ " + song.title).assertDoesNotExist()
        ui.onNodeWithContentDescription("定位当前歌曲").performClick()
        ui.onNodeWithText("▶ " + song.title).assertIsDisplayed()
        assertFalse(c.state.value.wantsPlay)
    }

    @Test fun singleHitRetainsPreviousQueueAndCanSkipBothWaysAtBoundary() {
        val model = prepare()
        val c = model.connection
        val pair = listOf("Tingyu-440","Tingyu-660").map { title ->
            model.state.value.ready.first { it.title == title }
        }
        ui.runOnIdle { model.play(pair, pair.first().trackId) }
        await { c.state.value.isPlaying }
        val entries = c.state.value.queue
        search("Tingyu-660")
        ui.onNode(row("Tingyu-660")).performClick()
        await { c.state.value.title == "Tingyu-660" && c.state.value.isPlaying }
        assertEquals(entries, c.state.value.queue)
        assertTrue(c.state.value.canNext)
        ui.onNodeWithContentDescription("下一首").performClick()
        await { c.state.value.title == "Tingyu-440" }
        ui.runOnIdle { c.send(PlaybackCommand.Previous) }
        await { c.state.value.title == "Tingyu-660" }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
    }

    @Test fun singleHitWithoutQueueUsesPlayableLibrary() {
        val model = prepare()
        search("Tingyu-440")
        ui.onNode(row("Tingyu-440")).performClick()
        val c = model.connection
        await { c.state.value.isPlaying }
        assertEquals("Tingyu-440", c.state.value.title)
        assertEquals(model.state.value.ready.map { it.trackId }.toSet(), c.state.value.queue.map { it.key }.toSet())
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
    }

    @Test fun reshufflingSurvivesReopenAndOrdinarySongSelection() {
        val model = prepare()
        val c = model.connection
        val tracks = model.state.value.ready
        ui.runOnIdle { model.play(tracks, tracks.first().trackId) }
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.edit(QueueAction.Mode(PlayMode.Shuffle)) }
        await { c.state.value.mode == PlayMode.Shuffle }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        await { !c.state.value.wantsPlay }
        assertEquals(PlayMode.Shuffle, runBlocking { model.app.snapshots.restore() }!!.queue.mode)
        ui.activityRule.scenario.recreate()
        val reopened = ui.activity.model
        await { reopened.connection.state.value.connected }
        ui.runOnIdle { reopened.play(tracks, tracks.last().trackId) }
        await { reopened.connection.state.value.isPlaying }
        assertEquals(PlayMode.Shuffle, reopened.connection.state.value.mode)
        ui.runOnIdle { reopened.connection.send(PlaybackCommand.Pause) }
    }

    @Test fun removeAfterConfirmationSurvivesRefreshAndCanBeRestored() {
        val model = prepare()
        val c = model.connection
        val chosen = model.state.value.ready.first { it.title == "Tingyu-440" }
        val id = chosen.trackId
        val other = model.state.value.ready.first { it.title == "Tingyu-660" }.trackId
        val file = model.state.value.files.getValue(id)
        ui.runOnIdle { c.play(listOf(id, other, id), 0, PlayMode.Ordered) }
        await { c.state.value.isPlaying }
        search(chosen.title)
        ui.onNodeWithContentDescription("更多操作").performClick()
        ui.onNodeWithText("从曲库移除").performClick()
        ui.onNodeWithText("取消").performClick()
        ui.onNode(row(chosen.title)).assertIsDisplayed()
        ui.onNodeWithContentDescription("更多操作").performClick()
        ui.onNodeWithText("从曲库移除").performClick()
        ui.onNodeWithText("确认移除").performClick()
        await { id !in model.state.value.byId && c.state.value.queue.size == 1 }
        assertEquals(other, c.state.value.queue.single().key)
        await { c.state.value.isPlaying }
        ui.runOnIdle { c.send(PlaybackCommand.Pause) }
        runBlocking { model.scanner.scan(local.tingyu.player.library.ScanReason.Refresh).collect {} }
        assertNull(runBlocking { model.app.database.library().observeReady().first() }.find { it.trackId == id })
        assertTrue(ui.activity.contentResolver.openInputStream(android.net.Uri.parse(file.uri))!!.use { it.read() >= 0 })
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("已移除的歌曲", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("恢复").performClick()
        await { model.state.value.ready.any { it.trackId == id } }
    }
}
