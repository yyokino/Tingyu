package local.tingyu.player.lyrics

object LyricsImport {
    private val songLink = Regex("""(?i)https?://(?:y\.)?music\.163\.com/(?:#/|m/)?song/?\?([^\s#]+)""")
    private val url = Regex("""(?i)(?:https?://|www\.|music\.163\.com/)""")
    private val page = Regex("""(?i)^<(?:!doctype|html|head|body|script|\?xml)\b""")

    // 仅保留数字 ID，分享文案中的用户标识和其他参数不参与跳转。
    fun songId(raw: String): String? {
        val params = songLink.find(raw)?.groupValues?.get(1) ?: return null
        return params.split('&').singleOrNull { it.startsWith("id=") }?.removePrefix("id=")
            ?.takeIf { it.length in 1..18 && it.first() != '0' && it.all { ch -> ch in '0'..'9' } }
    }

    fun decode(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        return if ('�' in text) String(bytes, charset("GB18030")) else text
    }

    fun preview(raw: String, fromFile: Boolean = false): LyricsTimeline? {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty() || (!fromFile && text.length > 128 * 1024) || '\u0000' in raw ||
            '�' in text || page.containsMatchIn(text)) return null
        return LyricsParser.parse(text).takeIf { it.lines.isNotEmpty() && (it.timed || !url.containsMatchIn(text)) }
    }
}

fun LyricsTimeline.exceeds(durationMs: Long?): Boolean =
    durationMs != null && durationMs > 0 && (lines.lastOrNull()?.ms ?: 0) > durationMs
