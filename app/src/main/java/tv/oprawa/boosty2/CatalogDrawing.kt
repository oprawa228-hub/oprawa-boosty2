package tv.oprawa.boosty2

import kotlin.math.ceil

/** Skip complete rows above the clip, including when a long feed is restored. */
internal fun firstCatalogTile(first: Int, columns: Int, step: Float, gridY: Float, scroll: Float): Int {
    val skipped = ceil((scroll + 56f - gridY - step) / step).toInt().coerceAtLeast(0)
    return first + skipped * columns
}

/** Match all text metrics used for truncation. Tint and alignment don't affect its result. */
internal class LabelCache {
    private data class Key(val text: String, val size: Float, val width: Float, val bold: Boolean)
    private val values = object : LinkedHashMap<Key, String>(96, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, String>?) = size > 64
    }
    fun fit(text: String, size: Float, width: Float, bold: Boolean, measure: () -> String): String =
        values.getOrPut(Key(text, size, width, bold), measure)
    fun clear() = values.clear()
}
