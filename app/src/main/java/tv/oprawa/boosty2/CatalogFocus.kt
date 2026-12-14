package tv.oprawa.boosty2

/** Navigation over a snapshot of the catalog, independent of Android views. */
internal class CatalogFocus {
    private var section = HOME
    private var paths: List<String> = emptyList()
    private var hasMore = false
    private var requested: Int? = null
    private var returnPath: String? = null
    private var selected = 0
    private var restoring = false
    private var waitingPath: String? = null
    private var advancing = false
    private var upwards = false

    class Anchor internal constructor(
        internal val index: Int, internal val requested: Int?, internal val returnPath: String?
    )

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

    fun nearEnd() = advancing && !more && paths.isNotEmpty() &&
        (row >= gridRows - 2 || waitingPath != null)

    fun cancelWait() {
        advancing = false
        waitingPath = null
    }

    /** At most one row, beyond the cards already requested for the viewport. */
    fun prefetch(firstVisible: Int, lastVisible: Int): IntRange {
        if (firstVisible !in paths.indices || lastVisible !in firstVisible..paths.lastIndex) return IntRange.EMPTY
        val start = if (upwards) {
            if (firstVisible == 0) return IntRange.EMPTY
            if (hero && firstVisible == 1) return 0..0
            firstTile + ((firstVisible - firstTile) / columns - 1) * columns
        } else if (hero && lastVisible == 0) 1
        else firstTile + ((lastVisible - firstTile) / columns + 1) * columns
        if (start !in paths.indices) return IntRange.EMPTY
        return start until minOf(start + columns, paths.size)
    }

    fun reset(section: Int, index: Int) {
        cancelWait()
        upwards = false
        this.section = section
        paths = emptyList()
        hasMore = false
        selected = 0
        returnPath = null
        restoring = false
        requested = index.coerceAtLeast(0)
    }

    fun capture() = Anchor(selected, requested, returnPath)

    fun restore(anchor: Anchor, paths: List<String>, hasMore: Boolean) {
        cancelWait()
        upwards = false
        this.paths = paths.toList()
        this.hasMore = hasMore
        selected = anchor.index.coerceIn(0, if (hasMore) paths.size else paths.lastIndex.coerceAtLeast(0))
        requested = anchor.requested
        returnPath = if (more) anchor.returnPath else null
        restoring = paths.isNotEmpty()
    }

    /**
     * The new page initially contains only its first batch. Keep the unrefreshed
     * tail after a matching card so Back does not jump from a deep row to page one.
     * A terminal response or unrelated feed always supersedes the old snapshot.
     */
    fun refreshOrder(incoming: List<String>, status: String, limit: Int = 120): List<String> {
        val loading = status == "loading" || status == "more"
        if (loading && paths.isNotEmpty()) return paths
        if (status == "retry") {
            if (waitingPath != null) {
                returnPath = waitingPath
                selected = paths.size
                hasMore = true
            }
            cancelWait()
            return paths.ifEmpty { incoming }
        }
        if (restoring && status == "ready" && incoming.isNotEmpty() && incoming.size < paths.size) {
            val boundary = incoming.asReversed().firstNotNullOfOrNull { path ->
                paths.indexOf(path).takeIf { it >= 0 }
            } ?: -1
            if (boundary >= 0 && boundary < paths.lastIndex) {
                val seen = incoming.toHashSet()
                val tail = paths.subList(boundary + 1, paths.size).filterNot { it in seen }
                val budget = (limit - incoming.size).coerceAtLeast(0)
                // A new publication can otherwise push the selected last card past the cap.
                val target = if (more) returnPath else paths.getOrNull(selected)
                val saved = target?.let(tail::indexOf) ?: -1
                val offset = (saved + 1 - budget).coerceAtLeast(0)
                return incoming + tail.drop(offset).take(budget)
            }
        }
        if (!loading) restoring = false
        return incoming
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
        val pending = waitingPath
        if (pending != null) {
            if (paths.getOrNull(selected) != pending) cancelWait()
            else if (paths.size > previous.size && selected < paths.lastIndex) {
                // Perform exactly one downward move, preserving the original column.
                // If only the last partial row filled up, choose its first new card.
                val nextNew = ((selected + 1)..paths.lastIndex).firstOrNull { paths[it] !in previous }
                    ?: return
                val destination = when {
                    row < 0 -> firstTile
                    row + 1 < gridRows -> minOf(paths.lastIndex, selected + columns)
                    else -> nextNew
                }
                select(destination)
            }
        }
    }

    /** The footer spans all columns. Up goes back to the card used to enter it. */
    private fun lastRowIndex(): Int {
        val saved = returnPath?.let(paths::indexOf) ?: -1
        val start = firstTile + (gridRows - 1) * columns
        return if (saved >= 0 && saved >= start) saved else paths.lastIndex.coerceAtLeast(0)
    }

    fun select(index: Int) {
        waitingPath = null
        requested = null
        val last = if (hasMore) paths.size else paths.lastIndex.coerceAtLeast(0)
        val next = index.coerceIn(0, last)
        if (hasMore && next == paths.size && !more) returnPath = paths.getOrNull(selected)
        selected = next
        if (!more) returnPath = null
    }

    /** Only the left edge hands control to the navigation rail. */
    fun move(key: Int, automatic: Boolean = false): Boolean {
        requested = null
        if (key != DOWN) cancelWait()
        advancing = key == DOWN || key == RIGHT
        if (key == DOWN || key == UP) upwards = key == UP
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
                automatic -> waitingPath = paths[selected]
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
