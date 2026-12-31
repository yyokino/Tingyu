package local.tingyu.player.metadata

data class NameCandidate(val title: String, val artist: String? = null)

object FilenameParser {
    private val prefix = Regex("""^\d{1,3}[.、]\s*(?=\S)""")
    // 只在同一对括号内判断版本标记，避免缺失右括号时反复回扫。
    private const val LABEL = """[^（(）)\[\]]"""
    val version = Regex("""(?i)[(（\[]((?=$LABEL*?(?:live|现场|remix|伴奏|版))$LABEL*)[）)\]]""")

    fun parse(name: String): List<NameCandidate> {
        val stem = name.substringBeforeLast('.').trim().replaceFirst(prefix, "")
        val parts = stem.split(Regex("""\s*[-－–]\s*"""), limit = 2).map { it.trim() }
        if (parts.size != 2 || parts.any { it.isBlank() }) return listOf(NameCandidate(stem.ifBlank { name }))
        val (a,b) = parts
        return listOf(NameCandidate(b,a), NameCandidate(a,b)).sortedByDescending { version.containsMatchIn(it.title) }
    }
}
