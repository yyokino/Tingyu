package local.tingyu.player.metadata

internal const val MAX_METADATA_CHARS = 4096
internal fun String?.shortTag() = this?.takeIf { it.length <= MAX_METADATA_CHARS }

data class FileFacts(
    val name: String, val title: String? = null, val artist: String? = null, val album: String? = null,
    val format: String? = null, val sampleRate: Long? = null, val bitDepth: Long? = null,
    val durationMs: Long? = null, val bitrate: Long? = null,
    val lyrics: String? = null, val picture: ByteArray? = null,
    val replayGain: String? = null, val replayPeak: String? = null,
)
enum class Field(val label: String) {
    Title("歌名"), Artist("歌手"), Album("专辑"), Cover("封面"), Lyrics("歌词");
    val key get() = name.lowercase()
}
data class SourceRef(val value: String, val type: String = "text")
data class FieldChoice(val field: Field, val ref: SourceRef?, val revision: Long)
data class ResolvedValue(val value: String?, val source: String, val revision: Long, val locked: Boolean)
data class ResolvedFields(val fields: Map<Field, ResolvedValue>, val candidates: List<NameCandidate>) {
    val title get() = fields.getValue(Field.Title).value.orEmpty()
    val artist get() = fields.getValue(Field.Artist).value
    val album get() = fields.getValue(Field.Album).value
}

object LocalResolver {
    fun resolve(facts: FileFacts, choices: List<FieldChoice> = emptyList()): ResolvedFields {
        fun reliable(s: String?) = s.shortTag()?.trim()?.takeUnless {
            it.lowercase() in setOf("kuwo","unknown","<unknown>","未知") || it.all { ch -> ch in "?？�" }
        }
        val candidates = FilenameParser.parse(facts.name)
        val artist = reliable(facts.artist)
        val title = reliable(facts.title)
        val supported = candidates.firstOrNull { it.title == title || it.artist != null && it.artist == artist }
            ?: candidates.singleOrNull { FilenameParser.version.containsMatchIn(it.title) }
        val best = supported ?: candidates.singleOrNull() ?: NameCandidate(facts.name.substringBeforeLast('.'))
        val fields = Field.entries.associateWith { field ->
            val choice = choices.find { it.field == field }
            val tag = when (field) {
                Field.Title -> title
                Field.Artist -> artist
                Field.Album -> reliable(facts.album)
                Field.Cover -> facts.picture?.let { "embedded" }
                Field.Lyrics -> facts.lyrics?.takeIf { it.isNotBlank() }?.let { "embedded" }
            }
            val fallback = when (field) {
                Field.Title -> best.title
                Field.Artist -> best.artist
                else -> null
            }
            val source = when {
                choice?.ref != null -> "手选"
                tag != null -> "内嵌"
                fallback != null -> if (supported == null && candidates.size > 1) "文件名 · 待确认" else "文件名"
                else -> "未知"
            }
            ResolvedValue(choice?.ref?.value ?: tag ?: fallback, source, choice?.revision ?: 0, choice?.ref != null)
        }
        return ResolvedFields(fields, candidates)
    }
}
