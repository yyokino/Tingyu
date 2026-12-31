package local.tingyu.player.playback

enum class PlayMode(val label: String) {
    Ordered("顺序播放"), All("列表循环"), One("单曲循环"), Shuffle("随机播放")
}

data class QueueState(
    val base: List<Entry>, val order: List<Entry>, val currentId: String?,
    val mode: PlayMode = PlayMode.Ordered, val revision: Long = 0, val ended: Boolean = false,
    val searchWrap: Boolean = false,
) {
    val index get() = order.indexOfFirst { it.id == currentId }
}

sealed interface QueueAction {
    data class Mode(val mode: PlayMode) : QueueAction
    data class Move(val id: String, val target: String) : QueueAction
    data class Remove(val id: String) : QueueAction
    data class Exclude(val keys: Set<String>) : QueueAction
    data class Insert(val entry: Entry) : QueueAction
    data class Select(val id: String) : QueueAction
    data class Next(val natural: Boolean) : QueueAction
    data object Previous : QueueAction
    data object Clear : QueueAction
}

object QueuePolicy {
    // 单条命中不替换已有的可用队列，保留手动排序、随机顺序和重复项的身份。
    fun search(queue: QueueState, hit: Entry, available: Set<String>, library: () -> List<Entry>): QueueState {
        val stale = queue.order.mapNotNullTo(mutableSetOf()) { it.key.takeUnless(available::contains) }
        val usable = reduce(queue, QueueAction.Exclude(stale))
        val selected = if (usable.order.none { it.key != hit.key }) {
            val items = library()
            val id = items.first { it.key == hit.key }.id
            reduce(QueueState(items, items, id), QueueAction.Mode(queue.mode))
        } else {
            val existing = usable.order.firstOrNull { it.id == usable.currentId && it.key == hit.key }
                ?: usable.order.firstOrNull { it.key == hit.key }
            if (existing != null) usable.copy(currentId = existing.id)
            else reduce(usable, QueueAction.Insert(hit)).copy(currentId = hit.id)
        }
        return selected.copy(revision = queue.revision + 1, ended = false, searchWrap = true)
    }

    fun reduce(queue: QueueState, action: QueueAction): QueueState = with(queue) {
        val at = index
        if (at < 0) return queue
        val current = order[at]
        fun edited(items: List<Entry>, original: List<Entry> = if (mode == PlayMode.Shuffle) base else items,
                   id: String? = currentId) =
            QueueState(original, items, id, mode, revision + 1, searchWrap = searchWrap && items.isNotEmpty())

        when (action) {
            is QueueAction.Next -> when {
                mode == PlayMode.One && action.natural -> copy(ended = false)
                at < order.lastIndex -> copy(currentId = order[at + 1].id, ended = false)
                mode == PlayMode.Ordered && (action.natural || !searchWrap) -> copy(ended = action.natural)
                mode == PlayMode.Shuffle -> {
                    val next = order.shuffled().toMutableList()
                    val distinct = next.indexOfFirst { it.key != current.key }
                    if (distinct > 0) next.add(0, next.removeAt(distinct))
                    edited(next, id = next.first().id)
                }
                else -> copy(currentId = order.first().id, ended = false)
            }
            QueueAction.Previous -> copy(currentId = when {
                at > 0 -> order[at - 1].id
                searchWrap || mode == PlayMode.All || mode == PlayMode.One -> order.last().id
                else -> currentId
            }, ended = false)
            is QueueAction.Mode -> {
                if (mode == action.mode) return queue
                val items = if (action.mode == PlayMode.Shuffle)
                    listOf(current) + base.filterNot { it.id == currentId }.shuffled() else base
                edited(items, base).copy(mode = action.mode)
            }
            is QueueAction.Move -> {
                val from = order.indexOfFirst { it.id == action.id }
                val to = order.indexOfFirst { it.id == action.target }
                if (from < 0 || to < 0 || from == to) return queue
                edited(order.toMutableList().apply { add(to, removeAt(from)) })
            }
            is QueueAction.Remove -> {
                if (order.none { it.id == action.id }) return queue
                val items = order.filterNot { it.id == action.id }
                val id = if (action.id != currentId) currentId else (items.getOrNull(at) ?: items.lastOrNull())?.id
                edited(items, base.filterNot { it.id == action.id }, id)
            }
            is QueueAction.Exclude -> {
                if (action.keys.isEmpty() || order.none { it.key in action.keys }) return queue
                val items = order.filterNot { it.key in action.keys }
                val id = order.asSequence().drop(at).firstOrNull { it.key !in action.keys }?.id
                    ?: items.lastOrNull()?.id
                edited(items, base.filterNot { it.key in action.keys }, id)
            }
            is QueueAction.Insert -> {
                if (order.any { it.id == action.entry.id }) return queue
                fun insert(list: List<Entry>) = list.toMutableList().apply {
                    add(indexOfFirst { it.id == currentId } + 1, action.entry)
                }
                edited(insert(order), insert(base))
            }
            is QueueAction.Select -> if (order.any { it.id == action.id })
                copy(currentId = action.id, ended = false) else queue
            QueueAction.Clear -> edited(emptyList(), emptyList(), null)
        }
    }
}
