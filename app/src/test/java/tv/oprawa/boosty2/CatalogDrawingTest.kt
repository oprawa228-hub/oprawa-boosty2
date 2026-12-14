package tv.oprawa.boosty2

import org.junit.Assert.*
import org.junit.Test

class CatalogDrawingTest {
    @Test fun restoredViewportStartsAtTheSameTileAsFullScan() {
        for (first in 0..1) for (columns in 3..4) {
            val step = if (columns == 4) 211f else 222f
            val grid = if (first == 1) 298f else 100f
            for (row in 0..200) for (delta in listOf(-1f, 0f, .5f, 1f, 100f)) {
                val scroll = grid + step * row - 56f + delta
                val expected = (first..1000).first { grid + ((it-first)/columns)*step + step >= scroll + 56f }
                assertEquals(expected, firstCatalogTile(first,columns,step,grid,scroll))
            }
        }
    }

    @Test fun onlyReuseLabelsWithExactlyMatchingMetrics() {
        val cache = LabelCache()
        var calls = 0
        fun label(text: String = "Автор", size: Float = 12f, width: Float = 90f, bold: Boolean = false) =
            cache.fit(text,size,width,bold) { (++calls).toString() }
        repeat(30) { assertEquals("1", label()) }
        assertEquals("2", label(width = 89f))
        assertEquals("3", label(size = 13f))
        assertEquals("4", label(bold = true))
        assertEquals("5", label("Канал"))
        repeat(64) { label("item$it") }
        assertEquals("70", label())
        cache.clear()
        assertEquals("71", label())
    }
}
