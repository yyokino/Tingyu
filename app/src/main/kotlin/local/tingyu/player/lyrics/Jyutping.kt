package local.tingyu.player.lyrics

import java.io.BufferedReader

/** 最长四字词优先。无汉字读音的行不重复显示，混排行保留原有标点和外文。 */
internal class Jyutping(reader: BufferedReader) {
    private val entries = HashMap<String, String>(60000)
    private val longest = IntArray(65536)

    init {
        reader.useLines { lines ->
            lines.forEach { row ->
                val key = row.substringBefore('\t')
                entries[key] = row.substringAfter('\t')
                longest[key.first().code] = maxOf(longest[key.first().code], key.length)
            }
        }
    }

    fun reading(text: String): String? {
        val result = StringBuilder()
        var i = 0
        var afterSound = false
        var converted = false
        while (i < text.length) {
            val c = text[i]
            var size = minOf(longest[c.code], text.length - i)
            var sound: String? = null
            while (size > 0) {
                sound = entries[text.substring(i, i + size)]
                if (sound != null) break
                size--
            }
            if (sound != null) {
                val previous = text.getOrNull(i - 1)
                if (afterSound || previous?.isLetterOrDigit() == true || previous?.isLowSurrogate() == true)
                    result.append(' ')
                result.append(sound)
                i += size
                converted = true
            } else {
                if (afterSound && (c.isLetterOrDigit() || c.isHighSurrogate())) result.append(' ')
                result.append(c)
                i++
            }
            afterSound = sound != null
        }
        return if (converted) result.toString() else null
    }
}

private val cantonese = Regex("""[粤粵][语語]|[广廣][东東][话話]|[粤粵]版|[（(【\[]\s*[粤粵]\s*[）)】\]]|\bcantonese\b""", RegexOption.IGNORE_CASE)
private val mandarin = Regex("""[国國][语語]|普通[话話]|[国國]版|[（(【\[]\s*[国國]\s*[）)】\]]|\bmandarin\b""", RegexOption.IGNORE_CASE)
private val version = Regex("""[（(【\[]\s*([粤粵国國](?:[语語])?|普通[话話]|cantonese|mandarin)\s*版?\s*[）)】\]]""", RegexOption.IGNORE_CASE)
private val colloquial = Regex("我哋|你哋|佢哋|唔係|唔系|冇得|點解|点解|乜嘢|乜野|喺度|咁樣|咁样|鍾意|钟意|而家|邊個|边个")
private const val markers = "哋嘅喺唔咗佢啲乜冇嘢咁嗰嚟揾搵睇畀"

internal fun isCantonese(title: String, filename: String?, lyrics: LyricsTimeline,
                         album: String? = null, folder: String? = null): Boolean {
    fun classify(label: String): Boolean? {
        val normalized = label.replace('_', ' ')
        return when {
            mandarin.containsMatchIn(normalized) -> false
            cantonese.containsMatchIn(normalized) -> true
            else -> null
        }
    }
    for (label in listOfNotNull(title, filename)) classify(label)?.let { return it }
    for (line in lyrics.lines.take(3)) {
        val marker = version.find(line.text)?.value ?: continue
        classify(marker)?.let { return it }
    }
    for (label in listOfNotNull(album, folder)) classify(label)?.let { return it }
    // 书面中文、繁体字和歌手身份都不能单独证明语种。仅检查原文。
    var first: Char? = null
    for (line in lyrics.lines) {
        if (colloquial.containsMatchIn(line.text)) return true
        for (ch in line.text) if (ch in markers) {
            if (first != null && ch != first) return true
            first = ch
        }
    }
    return false
}
