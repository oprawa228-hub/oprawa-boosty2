package tv.oprawa.boosty2

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.StringReader

internal data class FeedPage(val items: List<FeedItem>, val next: String?) {
    override fun toString() = "FeedPage"
}

// Keep transient playback choices out of Library.Entry and generated data-class strings.
internal class FeedItem(
    val entry: Library.Entry, val video: Boolean, val cover: String, val avatar: String,
    val sources: List<PlaybackPolicy>
)

internal object FeedParser {
    private const val MAX_JSON = 4 * 1024 * 1024
    private const val MAX_ROWS = 120
    private const val MAX_BLOCKS = 128
    private const val MAX_VIDEOS = 16
    private val authorSlug = Regex("[a-zA-Z0-9._-]{1,160}")
    private val numericOffset = Regex("[0-9]{1,20}")

    @JvmStatic fun parse(json: String, section: Int, path: String): FeedPage? {
        if (json.length !in 2..MAX_JSON) return null
        if (section == 8 || section == 9) {
            if (path.isEmpty() || path.length > 205 || (section == 9) != path.contains("/posts/") ||
                Library.Entry(path, "", "", 0, 0).path != path) return null
        }
        val root = read(json).obj() ?: return null
        if (section == 9) {
            val record = if (root.has("id")) root else root.obj("data") ?: return null
            val item = post(record, section, path) ?: return null
            return FeedPage(listOf(item), null)
        }
        val rows = when (section) {
            1, 3 -> root.obj("data")?.array("posts")
            2, 8 -> root.array("data")
            else -> null
        } ?: return null
        val items = LinkedHashMap<String, FeedItem>()
        for (row in rows.objects(MAX_ROWS)) {
            if (section == 2) {
                val item = subscription(row.obj("blog") ?: continue) ?: continue
                items.putIfAbsent(item.entry.path, item)
                continue
            }
            val record = if (row.has("post")) (row.obj("post") ?: continue) else row
            val item = post(record, section, path) ?: continue
            // A locked copy takes precedence over any conflicting duplicate on this page.
            if (record.flag("hasAccess") == true) items.putIfAbsent(item.entry.path, item)
            else items[item.entry.path] = item
        }
        if (rows.size() > 0 && items.isEmpty()) return null
        return FeedPage(items.values.toList(), offset(root.obj("extra")))
    }

    private fun subscription(blog: JsonObject): FeedItem? {
        val owner = blog.obj("owner")
        val slug = blog.string("blogUrl", 160)?.takeIf(authorSlug::matches) ?: return null
        val name = owner?.string("name") ?: blog.string("title") ?: slug
        val entry = Library.Entry("/$slug", name, name, 0, 0)
        if (entry.path != "/$slug") return null
        return FeedItem(entry, false, "", owner?.image("avatarUrl").orEmpty(), emptyList())
    }

    private fun post(row: JsonObject, section: Int, path: String): FeedItem? {
        val user = row.obj("user")
        val blog = row.obj("blog")
        val userSlug = user?.string("blogUrl", 160)
        val blogSlug = blog?.string("blogUrl", 160)
        if (userSlug != null && blogSlug != null && userSlug != blogSlug) return null
        val slug = (userSlug ?: blogSlug)?.takeIf(authorSlug::matches) ?: return null
        val id = row.string("id", 36)?.takeIf { it.length == 36 } ?: return null
        val route = "/$slug/posts/$id"
        if ((section == 8 && path != "/$slug") || (section == 9 && path != route)) return null
        val owner = blog?.obj("owner")
        val name = user?.string("name") ?: owner?.string("name") ?: blog?.string("title") ?: slug
        val avatar = user?.image("avatarUrl") ?: owner?.image("avatarUrl")
        val allowed = row.flag("hasAccess") == true
        var headline = row.string("title")
        var image: String? = null
        var preview: String? = null
        var video = false
        val sources = ArrayList<PlaybackPolicy>()
        fun blocks(data: JsonArray?, teaser: Boolean) {
            for (block in data?.objects(MAX_BLOCKS) ?: return) {
                when (block.string("type", 32)) {
                    "text", "header" -> if (headline == null) headline = caption(block)
                    "image" -> if (image == null) image = block.image("url")
                    "ok_video" -> {
                        if (teaser || (block.get("isInvalid")?.isJsonNull == false && block.flag("isInvalid") != false)) continue
                        video = true
                        if (headline == null) headline = block.string("title")
                        if (preview == null) preview = block.image("preview") ?: block.image("defaultPreview")
                        if (sources.size >= MAX_VIDEOS) continue
                        val policy = PlaybackPolicy()
                        for (choice in block.array("playerUrls")?.objects(32) ?: continue) {
                            policy.add(choice.string("type", 32) ?: continue, choice.string("url", 12288) ?: continue)
                        }
                        if (policy.sources.isNotEmpty()) sources.add(policy)
                    }
                }
            }
        }
        if (allowed) blocks(row.array("data"), false)
        if (headline == null || (preview == null && image == null)) blocks(row.array("teaser"), true)
        val title = headline ?: if (video) "Видео" else "Публикация"
        val entry = Library.Entry(route, title, name, 0, 0)
        if (entry.path != route) return null
        return FeedItem(entry, video, preview ?: image.orEmpty(), avatar.orEmpty(), sources)
    }

    private fun caption(block: JsonObject): String? {
        val value = block.string("content", 8192)?.trim() ?: return null
        if (!value.startsWith("[")) return value.take(512)
        val parts = read(value)?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return if (parts.size() == 0) null else parts[0].text()?.take(512)?.takeIf { it.isNotBlank() }
    }

    private fun offset(extra: JsonObject?): String? {
        if (extra == null || extra.flag("isLast") == true) return null
        val value = extra.get("offset")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
        if (value.isNumber) return value.asString.takeIf(numericOffset::matches)
        return value.text()?.takeIf { it.length in 1..1024 && it.isNotBlank() && it.none(Char::isISOControl) }
    }

    private fun read(raw: String): JsonElement? = try {
        JsonReader(StringReader(raw)).use { reader ->
            reader.strictness = Strictness.STRICT
            JsonParser.parseReader(reader).takeIf { reader.peek() == JsonToken.END_DOCUMENT }
        }
    } catch (_: JsonParseException) { null } catch (_: IOException) { null }

    private fun JsonElement?.obj() = this?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.obj(key: String) = get(key).obj()
    private fun JsonObject.array(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
    private fun JsonArray.objects(limit: Int) = asSequence().take(limit).mapNotNull { it.obj() }
    private fun JsonObject.flag(key: String) = get(key)?.takeIf { it.isJsonPrimitive &&
        it.asJsonPrimitive.isBoolean }?.asBoolean
    private fun JsonElement?.text() = this?.takeIf { it.isJsonPrimitive &&
        it.asJsonPrimitive.isString }?.asString
    private fun JsonObject.string(key: String, max: Int = 512) =
        get(key).text()?.takeIf { it.length in 1..max && it.isNotBlank() }
    private fun JsonObject.image(key: String) = string(key, ArtworkPolicy.MAX_URL)?.let { ArtworkPolicy.address(it) }
}
