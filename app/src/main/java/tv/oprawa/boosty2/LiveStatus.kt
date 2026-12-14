package tv.oprawa.boosty2

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.StringReader

/** Ephemeral result for the selected blog. No stream identity, article, or payload is retained. */
internal class LiveStatus private constructor(val available: Boolean, val sources: PlaybackPolicy) {
    companion object {
        const val LIMIT = 1024 * 1024
        private val fields = setOf("id", "isOnline", "hasAccess", "blogUrl", "blog", "user", "data")

        // A missing/invalid response cannot establish access. HTTP 204 explicitly means offline.
        fun parse(path: String, code: Int, json: String): LiveStatus? {
            if (FeedRoutes.live(path) == null || json.length > LIMIT) return null
            val policy = PlaybackPolicy()
            if (code == 204 && json.isEmpty()) return LiveStatus(false, policy)
            if (code != 200) return null
            val root = record(json) ?: return null
            val id = root.get("id")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
            if (id.isString) {
                val value = id.asString
                if (value.length !in 1..160 || value.isBlank() || value.any(Char::isISOControl)) return null
            } else if (!id.isNumber || id.asString.toDoubleOrNull()?.isFinite() != true) return null

            val slug = path.substring(1)
            for (owner in listOfNotNull(root, root.get("blog").obj(), root.get("user").obj())) {
                if (owner.has("blogUrl") && owner.string("blogUrl") != slug) return null
            }
            val online = root.flag("isOnline") ?: return null
            val allowed = root.flag("hasAccess") ?: return null
            if (!online || !allowed) return LiveStatus(false, policy)

            // An authorized stream may be playable only by the website. Do not mix in
            // archived recordings, teasers, DVR playlists or on-demand alternatives.
            val blocks = root.get("data")
            if (blocks != null && !blocks.isJsonNull && !blocks.isJsonArray) return null
            for (block in blocks.objects(64)) {
                if (block.string("type") != "ok_stream" || block.invalid()) continue
                for (choice in block.get("playerUrls").objects(32)) {
                    if (choice.invalid()) continue
                    val format = when (choice.string("type")) {
                        "live_hls" -> "hls"
                        "live_dash" -> "dash"
                        else -> continue
                    }
                    val url = choice.string("url") ?: continue
                    policy.add(format, url)
                }
            }
            return LiveStatus(true, policy)
        }

        // Do not let a duplicate field replace an earlier denial. Skip unrelated metadata.
        private fun record(json: String): JsonObject? = try {
            JsonReader(StringReader(json)).use { input ->
                input.strictness = Strictness.STRICT
                if (input.peek() != JsonToken.BEGIN_OBJECT) return@use null
                val result = JsonObject()
                input.beginObject()
                while (input.hasNext()) {
                    val key = input.nextName()
                    if (key !in fields) input.skipValue()
                    else {
                        if (result.has(key)) return@use null
                        result.add(key, JsonParser.parseReader(input))
                    }
                }
                input.endObject()
                result.takeIf { input.peek() == JsonToken.END_DOCUMENT }
            }
        } catch (_: IOException) { null } catch (_: JsonParseException) { null }
          catch (_: IllegalStateException) { null }

        private fun JsonElement?.obj() = this?.takeIf { it.isJsonObject }?.asJsonObject
        private fun JsonElement?.objects(max: Int) = this?.takeIf { it.isJsonArray }?.asJsonArray
            ?.asSequence()?.take(max)?.mapNotNull { it.obj() } ?: emptySequence()
        private fun JsonObject.string(key: String) = get(key)?.takeIf {
            it.isJsonPrimitive && it.asJsonPrimitive.isString
        }?.asString
        private fun JsonObject.flag(key: String) = get(key)?.takeIf {
            it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
        }?.asBoolean
        private fun JsonObject.invalid() = get("isInvalid")?.isJsonNull == false && flag("isInvalid") != false
    }
}
