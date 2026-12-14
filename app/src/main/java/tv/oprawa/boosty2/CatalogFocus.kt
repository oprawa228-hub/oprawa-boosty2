package tv.oprawa.boosty2

/** Navigation over a snapshot of the catalog, independent of Android views. */
internal class CatalogFocus {
    private var section = HOME
    private var paths: List<String> = emptyList()
    private var hasMore = false
    private var requested: Int? = null
    private var returnPath: String? = null
    private var selected = 0

    val index: Int get() = selected
    val hero: Boolean get() = paths.isNotEmpty() && (section == HOME || section == POST)
    val columns: Int get() = if (section == SUBSCRIPTIONS) 4 else 3
    val more: Boolean get() = hasMore && selected == paths.size
    private val firstTile: Int get() = if (hero) 1 else 0
    private val gridRows: Int get() = (paths.size - firstTile + columns - 1) / columns

    val row: Int get() = when {
        more -> gridRows
        selected < firstTile -> -1
        else -> (selected - firstTile) / columns
    }

    fun reset(section: Int, index: Int) {
        this.section = section
        paths = emptyList()
        hasMore = false
        selected = 0
        returnPath = null
        requested = index.coerceAtLeast(0)
    }

    fun submit(paths: List<String>, hasMore: Boolean) {
        val previous = this.paths
        val wasMore = more
        val focused = previous.getOrNull(selected)
        this.paths = paths.toList()
        this.hasMore = hasMore

        // A partially loaded list must not mistake the requested card for its footer.
        val target = requested
        selected = when {
            paths.isEmpty() -> 0
            target != null -> {
                if (target in paths.indices) requested = null
                target.coerceAtMost(paths.lastIndex)
            }
            wasMore && paths.size > previous.size -> {
                val old = previous.toHashSet()
                paths.indexOfFirst { it !in old }.takeIf { it >= 0 } ?: previous.size
            }
            wasMore -> if (hasMore) paths.size else lastRowIndex()
            else -> focused?.let(paths::indexOf)?.takeIf { it >= 0 }
                ?: selected.coerceAtMost(paths.lastIndex)
        }
        if (!more) returnPath = null
    }

    /** The footer spans all columns. Up goes back to the card used to enter it. */
    private fun lastRowIndex(): Int {
        val saved = returnPath?.let(paths::indexOf) ?: -1
        val start = firstTile + (gridRows - 1) * columns
        return if (saved >= 0 && saved >= start) saved else paths.lastIndex.coerceAtLeast(0)
    }

    fun select(index: Int) {
        requested = null
        val last = if (hasMore) paths.size else paths.lastIndex.coerceAtLeast(0)
        val next = index.coerceIn(0, last)
        if (hasMore && next == paths.size && !more) returnPath = paths.getOrNull(selected)
        selected = next
        if (!more) returnPath = null
    }

    /** Only the left edge hands control to the navigation rail. */
    fun move(key: Int): Boolean {
        requested = null
        if (paths.isEmpty()) return key != LEFT
        if (more) {
            if (key == UP) select(lastRowIndex())
            return key != LEFT
        }
        val col = if (selected < firstTile) 0 else (selected - firstTile) % columns
        when (key) {
            LEFT -> if (col == 0) return false else select(selected - 1)
            RIGHT -> if (col < columns - 1 && selected < paths.lastIndex) select(selected + 1)
            UP -> when {
                row > 0 -> select(selected - columns)
                hero -> select(0)
            }
            DOWN -> when {
                row < 0 && paths.size > 1 -> select(firstTile)
                row + 1 < gridRows -> select(minOf(paths.lastIndex, selected + columns))
                hasMore -> select(paths.size)
            }
        }
        return true
    }

    private companion object {
        const val HOME = 1
        const val SUBSCRIPTIONS = 2
        const val POST = 9
        const val UP = 19
        const val DOWN = 20
        const val LEFT = 21
        const val RIGHT = 22
    }
}
