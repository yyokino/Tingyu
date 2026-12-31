package local.tingyu.player.library

import java.nio.charset.Charset
import java.text.Collator
import java.util.Locale

object NameIndex {
    private val boundaries = listOf(1601,1637,1833,2078,2274,2302,2433,2594,2787,3106,3212,3472,
        3635,3722,3730,3858,4027,4086,4390,4558,4684,4925,5249)
    private val gb = Charset.forName("GB2312")

    // 一级汉字按拼音排列，超出该范围的字符由设备上的 ICU 补足。
    fun initial(title: String): String {
        val first = title.trimStart().firstOrNull()?.uppercaseChar() ?: return "#"
        if (first in 'A'..'Z') return first.toString()
        val bytes = first.toString().toByteArray(gb)
        if (bytes.size != 2) return "#"
        val index = ((bytes[0].toInt() and 255) - 160) * 100 + (bytes[1].toInt() and 255) - 160
        if (index !in 1601..5589) return "#"
        return "ABCDEFGHJKLMNOPQRSTWXYZ"[boundaries.indexOfLast { it <= index }].toString()
    }

    fun ordered(rows: List<LibraryRow>): List<LibraryRow> {
        val collator = Collator.getInstance(Locale.CHINA)
        return rows.sortedWith(compareBy<LibraryRow> { it.initial }.thenBy(collator) { it.title }.thenBy { it.id })
    }
}
