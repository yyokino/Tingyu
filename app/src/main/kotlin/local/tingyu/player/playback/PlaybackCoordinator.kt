package local.tingyu.player.playback

/** 仅在服务主线程运行。通道身份随交接轮换，逻辑队列不随物理通道排序。 */
class PlaybackCoordinator(
    private var primary: AudioChannel,
    private var spare: AudioChannel,
    private val now: () -> Long,
) {
    var queue = emptyList<Entry>()
        private set
    var index = 0
        private set
    val current get() = queue.getOrNull(index)
    var wantsPlay = false
        private set
    var ended = false
        private set
    var error: String? = null
        private set
    private val sleep = SleepPolicy()
    var deadline: Long? by sleep::deadline
    val stopsAtEnd get() = stopId != null
    var cancellation = 0L
        private set
    var fallback: String? = null
        private set
    private var base = emptyList<Entry>()
    var revision = 0L
        private set
    var mode = PlayMode.Ordered
        private set
    var repeatOne: Boolean
        get() = mode == PlayMode.One
        set(value) { edit(QueueAction.Mode(if (value) PlayMode.One else PlayMode.Ordered)) }
    private var searchWrap = false
    val state get() = QueueState(base, queue, current?.id, mode, revision, ended, searchWrap)
    val wrapManual get() = (mode != PlayMode.Ordered || searchWrap) && queue.size > 1
    val canNext get() = index < queue.lastIndex || wrapManual
    var round = 0L
        private set
    private fun applyQueue(next: QueueState) {
        queue = next.order
        base = next.base
        index = next.index.coerceAtLeast(0)
        mode = next.mode
        searchWrap = next.searchWrap
        revision = next.revision
    }
    var transitionId = 0L
        private set
    var commits = 0
        private set
    private var serial = 0L
    private var window = 0L
    private var gapless = true
    private var interrupted = false
    val blocked get() = interrupted
    private var stopId: String? by sleep::boundEntry
    private var skipped: String? = null
    private val failed = mutableSetOf<String>()

    private class Fade(var target: QueueState, val length: Long, val window: Long) {
        val next = target.order[target.index].id
        var retractAt: Long? = null
        var fraction = 0f
        var started = false
        var anchor: Long? = null
        var committed = false
        var stalledSince: Long? = null
        var pairedA = 0L
        var pairedB = 0L
    }
    private var fade: Fade? = null
    private val active get() = if (fade?.committed == true) spare else primary
    val sample get() = active.sample()
    val positionMs get() = sample.positionMs
    val outgoing get() = primary.sample()
    val incoming get() = fade?.let { spare.sample() }
    private val continuous get() = fade == null && gapless && window == 0L && stopId == null && !repeatOne

    fun start(items: List<Entry>, at: Int, overlapMs: Long, gapless: Boolean = true, mode: PlayMode = PlayMode.Ordered) {
        require(at in items.indices)
        val original = items.toList()
        val initial = QueueState(original, original, items[at].id, revision = revision + 1)
        start(QueuePolicy.reduce(initial, QueueAction.Mode(mode)), overlapMs, gapless)
    }

    internal fun start(next: QueueState, overlapMs: Long, gapless: Boolean) {
        discardFade()
        applyQueue(next)
        window = overlapMs.coerceIn(0, 10_000)
        this.gapless = gapless
        wantsPlay = true
        interrupted = false
        commits = 0
        fallback = null
        cancelBinding()
        failed.clear()
        error = null
        load(index)
    }

    fun refreshSources() {
        if (current == null) return
        val sameRound = round
        accept(PlaybackEvent.Pause)
        load(index, positionMs)
        round = sameRound
    }

    fun restore(snapshot: SessionSnapshot) {
        applyQueue(snapshot.queue)
        wantsPlay = false
        if (current != null) load(index, snapshot.positionMs)
    }

    private fun load(at: Int, ms: Long = 0) {
        discardFade()
        if (index != at) cancelBinding()
        index = at
        round++
        ended = false
        skipped = null
        transitionId++
        if (continuous) primary.load(queue, index, ms, ++serial)
        else primary.load(listOf(queue[index]), 0, ms, ++serial)
        primary.gain(1f)
        if (wantsPlay && !interrupted) primary.play()
    }

    private fun pause() {
        primary.pause()
        spare.pause()
    }

    // 连续列表切换可能早于状态回调。先校准条目，再读取位置或执行暂停。
    internal fun syncCurrent() {
        if (!continuous || current == null) return
        val id = outgoing.entryId
        if (id == current?.id) return
        val at = queue.indexOfFirst { it.id == id }
        if (at >= 0) {
            index = at
            transitionId++
            round++
        }
    }

    fun accept(event: PlaybackEvent) {
        syncCurrent()
        if (sleep.evaluate(now(), current?.id, event) == SleepDecision.Expire) return expire()
        if (current == null) return
        when (event) {
            PlaybackEvent.Pause, PlaybackEvent.Interrupt -> {
                interrupted = event == PlaybackEvent.Interrupt && wantsPlay
                if (!interrupted) wantsPlay = false
                pause()
                return
            }
            PlaybackEvent.Play, PlaybackEvent.ResumeFocus -> {
                if (event == PlaybackEvent.ResumeFocus && !interrupted) return
                interrupted = false
                wantsPlay = true
                if (ended || sample.failed) {
                    failed.clear()
                    error = null
                    load(index)
                } else {
                    primary.play()
                    if (fade?.started == true) spare.play()
                }
                return
            }
            is PlaybackEvent.Ended -> {
                if (event.loadId != outgoing.loadId || event.transitionId != transitionId) return
                if (wantsPlay && !interrupted) finish()
                return
            }
            else -> Unit
        }
        if (wantsPlay && !interrupted) advance()
        when (event) {
            is PlaybackEvent.Seek -> {
                discardFade()
                ended = false
                primary.seek(event.ms.coerceIn(0, current?.durationMs ?: Long.MAX_VALUE))
            }
            is PlaybackEvent.Skip -> {
                if (event.offset == 1 && fade?.started == true && fade?.committed == false &&
                    (spare.sample().advancing || fade?.anchor != null && !spare.sample().failed)) {
                    commit()
                    discardFade()
                } else if (event.offset < 0 || canNext) {
                    discardFade()
                    val action = if (event.offset < 0) QueueAction.Previous else QueueAction.Next(false)
                    applyQueue(QueuePolicy.reduce(state, action))
                    if (current?.id != stopId) cancelBinding()
                    load(index)
                }
            }
            else -> Unit
        }
    }

    private fun advance() {
        val a = outgoing
        // 空音轨可能直接报告结束而没有解码错误。按不可读条目处理，避免循环模式不断重载。
        if (a.failed || (a.ended && a.positionMs == 0L) || spareFailedAfterCommit()) {
            if (fade?.committed == true && !spare.sample().failed) {
                discardFade()
            } else if (fade != null && spare.sample().ready && !spare.sample().failed) {
                spare.play()
                commit()
                discardFade()
            } else {
                failCurrent()
            }
            return
        }
        if (a.ended) {
            finish()
            return
        }
        val mix = fade
        if (mix == null) {
            if (!a.advancing || window == 0L || repeatOne || stopId != null || skipped == current?.id) return
            val length = a.durationMs ?: current?.durationMs ?: return
            if (queue.size < 2 || length - a.positionMs > window + TransitionPolicy.PRELOAD_MS) return
            val target = QueuePolicy.reduce(state, QueueAction.Next(true))
            if (target.ended) return
            val next = target.order[target.index]
            val w = TransitionPolicy.windowMs(window, length, next.durationMs)
            if (w == 0L || length - a.positionMs > w + TransitionPolicy.PRELOAD_MS) return
            fade = Fade(target, length, w)
            transitionId++
            try {
                spare.gain(0f)
                spare.load(listOf(next), 0, 0, ++serial)
            } catch (_: RuntimeException) {
                skipFade("备用通道不可用")
                return
            }
        }
        mix(a, fade ?: return)
    }

    private fun spareFailedAfterCommit() = fade?.committed == true && spare.sample().failed

    private fun failCurrent() {
        failed += queue[index].id
        error = "音频不可读、解码失败或播放停滞"
        val next = (1..queue.size).asSequence().map { index + it }
            .filter { mode != PlayMode.Ordered || it < queue.size }
            .map { it % queue.size }.firstOrNull { queue[it].id !in failed }
        if (stopId != null || next == null) stop() else load(next)
    }

    private fun mix(a: ChannelSample, f: Fade) {
        val b = spare.sample()
        f.retractAt?.let { start ->
            val t = ((a.positionMs - start) / 120f).coerceIn(0f,1f)
            val target = if (f.committed) 1f else 0f
            val x = f.fraction + (target - f.fraction) * t
            primary.gain(1f - x)
            spare.gain(x)
            if (t >= 1f || !b.advancing || !a.advancing) {
                discardFade()
                if (continuous) updatePlaylist()
            }
            return
        }
        val length = f.length
        val remaining = length - a.positionMs
        if (b.failed || b.ended || b.entryId != f.next) {
            if (f.committed) failCurrent() else skipFade("下一首预载失败")
            return
        }
        if (!f.started) {
            val w = f.window
            // 最短窗口预留三个采样周期静音启动，混音仍限于最后一秒。
            if (!a.advancing || !b.ready || remaining > maxOf(w,1120L)) return
            f.started = true
            spare.play()
            return
        }
        if (!a.advancing || !b.advancing || b.positionMs == 0L) {
            if (f.anchor != null) {
                val since = f.stalledSince ?: now().also { f.stalledSince = it }
                if (now() - since >= 1000) {
                    if (f.committed && !b.advancing) return failCurrent()
                    if (!a.advancing && b.advancing) commit()
                    skipped = current?.id
                    discardFade()
                }
            }
            return
        }
        f.stalledSince = null
        // 部分 AudioTrack 停滞时仍报告 isPlaying。按两路都推进的最后一帧判断，
        // 不以暂停时间或重复的事件回调计时。
        if (f.anchor != null) {
            val da = a.positionMs - f.pairedA
            val db = b.positionMs - f.pairedB
            if (da <= 0 || db <= 0) {
                if (da >= 1000) {
                    if (f.committed) failCurrent() else skipFade("下一首播放停滞")
                } else if (db >= 1000) {
                    commit()
                    discardFade()
                }
                return
            }
        }
        f.pairedA = a.positionMs
        f.pairedB = b.positionMs
        if (f.anchor == null) {
            if (remaining < 1000) {
                skipFade("准备时间不足")
                return
            }
            f.anchor = maxOf(a.positionMs, length - f.window)
        }
        val start = checkNotNull(f.anchor)
        val x = ((a.positionMs - start).toFloat() / (length - start)).coerceIn(0f, 1f)
        f.fraction = x
        primary.gain(1f - x)
        spare.gain(x)
        if (x >= 0.5f) commit()
        if (x >= 1f) discardFade()
    }

    private fun commit() {
        val f = fade ?: return
        if (f.committed) return
        f.committed = true
        applyQueue(f.target)
        round++
        commits++
    }

    private fun skipFade(reason: String) {
        fallback = "$reason，曲尾单路切换"
        skipped = current?.id
        discardFade()
    }

    private fun discardFade() {
        val f = fade ?: return
        if (f.committed) {
            val old = primary
            primary = spare
            spare = old
        }
        spare.clear()
        primary.gain(1f)
        fade = null
        transitionId++
    }

    private fun expire() {
        deadline = null
        wantsPlay = false
        interrupted = false
        pause()
        discardFade()
    }

    private fun finish() {
        val decision = sleep.evaluate(now(), current?.id, PlaybackEvent.Ended(outgoing.loadId, transitionId))
        if (decision == SleepDecision.Expire) return expire()
        if (fade?.retractAt != null) {
            val keptIncoming = fade?.committed == true
            discardFade()
            if (continuous) updatePlaylist()
            if (keptIncoming) return
        }
        if (fade?.committed == true || (fade?.anchor != null && spare.sample().advancing)) {
            commit()
            discardFade()
        } else {
            val next = QueuePolicy.reduce(state, QueueAction.Next(true))
            if (decision == SleepDecision.StopAtEnd || next.ended) {
                stopId = null
                stop()
            } else {
                applyQueue(next)
                load(index)
            }
        }
    }

    private fun stop() {
        pause()
        discardFade()
        wantsPlay = false
        ended = true
    }

    private fun cancelBinding() {
        if (stopId != null) cancellation++
        stopId = null
    }

    private fun updatePlaylist() {
        if (current == null || ended) return
        val items = if (continuous) queue else listOf(queue[index])
        if (!primary.updateQueue(items, if (continuous) index else 0)) {
            val sameRound = round
            load(index, positionMs)
            round = sameRound
        }
    }

    private fun retractFade() {
        val f = fade ?: return
        if (f.anchor == null || !wantsPlay || interrupted || f.fraction <= 0f) discardFade()
        else f.retractAt = outgoing.positionMs
    }

    fun configure(overlapMs: Long, gapless: Boolean) {
        if (window == overlapMs && this.gapless == gapless) return
        accept(PlaybackEvent.Tick)
        val wasContinuous = continuous
        window = overlapMs.coerceIn(0, 10_000)
        this.gapless = gapless
        if (window == 0L || fade?.started == false) retractFade()
        if (wasContinuous != continuous) updatePlaylist()
    }

    fun stopAtEnd(enabled: Boolean) {
        if (current == null || enabled == (stopId != null)) return
        accept(PlaybackEvent.Tick)
        retractFade()
        stopId = if (enabled) current?.id else null
        if (fade == null && gapless && window == 0L) updatePlaylist()
    }

    fun remove(id: String) = edit(QueueAction.Remove(id))

    fun edit(action: QueueAction) {
        accept(PlaybackEvent.Tick)
        val previous = state
        val next = QueuePolicy.reduce(previous, action)
        if (next === previous) return
        val mix = fade
        if (mix != null && action !is QueueAction.Select && next.currentId == previous.currentId &&
            next.mode != PlayMode.One && next.order.size > 1) {
            if (mix.committed && next.order.any { it.id == outgoing.entryId }) {
                applyQueue(next)
                return
            }
            val successor = QueuePolicy.reduce(next, QueueAction.Next(true))
            if (!mix.committed && !successor.ended && successor.currentId == mix.next) {
                mix.target = successor
                applyQueue(next)
                return
            }
        }
        discardFade()
        applyQueue(next)
        if (sleep.evaluate(now(), current?.id, PlaybackEvent.Tick) == SleepDecision.CancelBinding) cancelBinding()
        if (queue.isEmpty()) {
            stop()
            primary.clear()
            deadline = null
            stopId = null
            error = null
            interrupted = false
        } else if (current?.id != previous.currentId || action is QueueAction.Select) {
            load(index)
        } else if (gapless && window == 0L && !ended) {
            // 保留当前解码器及其进度，重排只替换它前后的项目。
            updatePlaylist()
        }
    }
}
