package tv.oprawa.boosty2

/** Scoped to one native catalog. Playback offers never enter navigation snapshots. */
internal class NativeListing {
    private val rows = linkedMapOf<String,FeedItem>()
    private val seen = hashSetOf<String>()
    private var received = 0L
    private var videoOnly = false
    var next: String? = null
        private set
    val items: List<FeedItem> get() = rows.values.toList()
    val state: String get() = when {
        rows.isEmpty() && next != null -> "continue"
        rows.isEmpty() -> "empty"
        next == null -> "end"
        else -> "ready"
    }
    fun reset(section: Int) {
        videoOnly = section == 3
        rows.clear()
        seen.clear()
        next = null
        received = 0L
    }
    fun append(page: FeedPage, now: Long) {
        if (rows.isEmpty()) received = now
        for (item in page.items) {
            val path = item.entry.path
            if (path.isEmpty()) continue
            if (videoOnly && !item.video) rows.remove(path)
            else if (rows.size < 120 || path in rows) rows[path] = item
        }
        next = page.next?.takeIf { rows.size < 120 && seen.size < 48 && seen.add(it) }
    }
    fun fresh(path: String, now: Long): FeedItem? =
        if (now-received in 0..90000) rows[path] else null
}
