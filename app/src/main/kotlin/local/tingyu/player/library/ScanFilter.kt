package local.tingyu.player.library

import org.json.JSONArray
import org.json.JSONObject

data class ScanFilter(
    val excludedFormats: Set<String> = emptySet(),
    val directories: Set<String> = emptySet(),
    val musicOnly: Boolean = true,
) {
    fun allows(row: MediaRow) = (!musicOnly || row.music) &&
        row.format.lowercase() !in excludedFormats && directories.none {
            row.directory.orEmpty().startsWith(it.trim('/') + "/", ignoreCase = true)
        }

    fun encode() = JSONObject().put("formats", JSONArray(excludedFormats))
        .put("directories", JSONArray(directories)).put("musicOnly", musicOnly).toString()

    companion object {
        fun decode(value: String?): ScanFilter {
            val json = value?.let { JSONObject(it) } ?: return ScanFilter()
            fun names(key: String) = json.getJSONArray(key).run { (0 until length()).map { getString(it) }.toSet() }
            return ScanFilter(names("formats"), names("directories"), json.getBoolean("musicOnly"))
        }
    }
}
