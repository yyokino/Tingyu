package local.tingyu.player.playback

class FakeChannel : AudioChannel {
    var id = 0L
    var position = 0L
    var running = false
    var stalled = false
    var failed = false
    var ended = false
    var level = 1f
    var entry = ""
    override fun load(items: List<Entry>, index: Int, start: Long, loadId: Long) {
        id = loadId
        entry = items[index].id
        position = start
        running = false
        ended = false
    }
    override fun play() { running = true }
    override fun pause() { running = false }
    override fun seek(ms: Long) { position = ms }
    override fun gain(value: Float) { level = value }
    override fun clear() { running = false; entry = "" }
    override fun sample() = ChannelSample(id, entry, position, running && !stalled, level,
        ready = !failed && !ended, ended = ended, failed = failed)
}
