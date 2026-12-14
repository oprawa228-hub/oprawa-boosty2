package tv.oprawa.boosty2

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Main-thread catalog cache. Network and bitmap work stay on two background workers. */
internal class Artwork(private val redraw: () -> Unit) {
    class Picture(val bitmap: Bitmap, val small: Boolean) {
        // Created only when displayed, bounded by the existing bitmap cache.
        val shader by lazy(LazyThreadSafetyMode.NONE) {
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }
    private val cache = object : LruCache<String, Picture>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Picture) = value.bitmap.allocationByteCount
    }
    private val ui = Handler(Looper.getMainLooper())
    private val workers = ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(MAX_TASKS)).apply { allowCoreThreadTimeOut(true) }
    private val jobs = mutableMapOf<String, Load>()
    private val failures = ArtworkFailures()
    private var paused = false
    private var closed = false
    private var deferred = false
    private var scheduled = false
    private val draw = Runnable {
        scheduled = false
        if (!paused && !closed) redraw()
    }

    @JvmOverloads
    fun get(url: String, avatar: Boolean = false): Bitmap? = picture(url, avatar)?.bitmap

    fun picture(url: String, avatar: Boolean): Picture? {
        if (closed || url.isEmpty() || url.length > ArtworkPolicy.MAX_URL) return null
        val hit = cache.get(url)
        if (paused || hit != null && (avatar || !hit.small)) return hit
        val job = jobs[url]
        if (job != null) {
            if (!avatar) job.small = false
        } else if (!failures.blocked(url, SystemClock.elapsedRealtime())) {
            if (jobs.size >= MAX_TASKS) deferred = true
            else {
                val next = Load(url, avatar)
                jobs[url] = next
                workers.execute(next)
            }
        }
        // A smaller avatar can remain visible during a one-time cover upgrade.
        return hit
    }

    private fun invalidateSoon() {
        if (!scheduled) {
            scheduled = true
            ui.postDelayed(draw, 16)
        }
    }

    fun pause() {
        if (paused) return
        paused = true
        for (job in jobs.values) job.cancel()
        workers.queue.clear()
        jobs.clear()
        ui.removeCallbacksAndMessages(null)
        scheduled = false
        deferred = false
    }

    fun resume() {
        if (!paused || closed) return
        paused = false
        invalidateSoon()
    }

    fun close() {
        if (closed) return
        closed = true
        pause()
        workers.shutdownNow()
        cache.evictAll()
        failures.clear()
    }

    private inner class Load(val url: String, @Volatile var small: Boolean) : Runnable {
        @Volatile private var canceled = false
        @Volatile private var current: Call? = null

        fun cancel() {
            canceled = true
            current?.cancel()
        }

        override fun run() {
            val picture = try {
                if (canceled) return
                val bytes = download()
                if (canceled) return
                if (bytes == null) null else decode(bytes,small)
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            } finally {
                current = null
            }
            if (canceled) return
            ui.post {
                // A late response cannot replace a new job after pause/resume.
                if (jobs[url] !== this) return@post
                jobs.remove(url)
                if (picture == null) failures.record(url, SystemClock.elapsedRealtime())
                else cache.put(url, picture)
                if (picture != null || deferred) invalidateSoon()
                deferred = false
            }
        }

        private fun download(): ByteArray? {
            var address = ArtworkPolicy.address(url) ?: return null
            for (hop in 0..2) {
                if (canceled) return null
                val request = Request.Builder().url(address)
                    .header("Accept", "image/webp,image/jpeg,image/png").build()
                val call = http.newCall(request)
                current = call
                if (canceled) return null
                call.execute().use { response ->
                    when (response.code) {
                        301, 302, 303, 307, 308 -> {
                            val location = response.header("Location") ?: return null
                            address = ArtworkPolicy.address(location, address) ?: return null
                        }
                        200 -> {
                            val body = response.body ?: return null
                            val mime = body.contentType()?.toString()?.substringBefore(';')
                                ?.trim()?.lowercase() ?: return null
                            return ArtworkPolicy.read(body.source(), mime, body.contentLength())
                        }
                        else -> return null
                    }
                }
            }
            return null
        }
    }

    private companion object {
        const val MAX_TASKS = 16
        // Never inherit a WebView session or the player's HTTP configuration.
        val http by lazy {
            OkHttpClient.Builder()
                .cache(null).cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(5, TimeUnit.SECONDS).readTimeout(7, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS).build()
        }

        fun decode(bytes: ByteArray, avatar: Boolean): Picture? {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            val sample = ArtworkPolicy.sample(opts.outWidth, opts.outHeight, avatar)
            if (sample == 0) return null
            opts.inJustDecodeBounds = false
            opts.inSampleSize = sample
            opts.inScaled = false
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            opts.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val scale = ArtworkPolicy.scale(raw.width, raw.height, avatar)
            if (scale >= 1.0) return Picture(raw, avatar)
            val result = Bitmap.createScaledBitmap(raw, max(1,(raw.width*scale).roundToInt()),
                max(1,(raw.height*scale).roundToInt()), true)
            if (raw !== result) raw.recycle()
            return Picture(result, avatar)
        }
    }
}

/** A failed image retries on a later draw, never through an independent polling loop. */
internal class ArtworkFailures {
    private val until = LinkedHashMap<String, Long>()
    fun record(key: String, now: Long) {
        if (until.size >= 128) until.remove(until.keys.first())
        until[key] = now + 60_000
    }
    fun blocked(key: String, now: Long): Boolean {
        val deadline = until[key] ?: return false
        if (now < deadline) return true
        until.remove(key)
        return false
    }
    fun clear() = until.clear()
}

internal object ArtworkPolicy {
    const val MAX_URL = 4096
    const val MAX_BYTES = 2 * 1024 * 1024
    private val hosts = setOf("images.boosty.to", "image.boosty.to", "img.boosty.to",
        "avatars.boosty.to", "static.boosty.to", "cdn.boosty.to", "boostycdn.com")
    private val pictures = Regex("""(?:[a-z0-9-]+\.)+(?:mycdn\.me|okcdn\.ru)""")
    private val media = Regex("""\.(?:mp4|m4v|webm|mkv|mov|ts|m3u8?|mpd|m4s|aac|mp3|svg|html?)(?:[;/]|$)""")
    private val session = Regex("""(?:^|[&;])(?:access_token|refresh_token|session|sessionid|authorization|cookie)=""")

    fun address(value: String, base: String? = null): String? {
        if (value.length > MAX_URL || value.isBlank()) return null
        val uri = try {
            if (base == null) URI(value) else URI(base).resolve(URI(value))
        } catch (_: URISyntaxException) { return null }
        if (!"https".equals(uri.scheme, true) || uri.rawUserInfo != null ||
            (uri.port != -1 && uri.port != 443) || uri.rawFragment != null) return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path?.lowercase() ?: return null
        if (path.length <= 1 || path.any { it == '\\' || it.isISOControl() } ||
            path.split('/').any { it == "." || it == ".." } || media.containsMatchIn(path) ||
            session.containsMatchIn(uri.query.orEmpty().lowercase())) return null
        if (host == "boosty.to") {
            if (!path.startsWith("/image/") && !path.startsWith("/images/") &&
                !path.startsWith("/avatars/")) return null
        } else if (host !in hosts && !host.endsWith(".boostycdn.com") && !pictures.matches(host)) return null
        return uri.toASCIIString().takeIf { it.length <= MAX_URL }
    }

    /** Bound decompressed bytes, including chunked responses with no Content-Length. */
    fun read(source: BufferedSource, mime: String, length: Long): ByteArray? {
        if (length != -1L && length !in 21L..MAX_BYTES.toLong()) return null
        if (mime != "image/jpeg" && mime != "image/png" && mime != "image/webp") return null
        if (!source.request(21)) return null
        val head = source.peek().readByteArray(21)
        fun signature(offset: Int, s: String) = s.indices.all { (head[offset+it].toInt() and 255) == s[it].code }
        val valid = when (mime) {
            "image/jpeg" -> signature(0,"\u00ff\u00d8\u00ff")
            "image/png" -> signature(0,"\u0089PNG\r\n\u001a\n")
            else -> signature(0,"RIFF") && signature(8,"WEBPVP8") &&
                (head[15].toInt() == 32 || head[15].toInt() == 76 ||
                    head[15].toInt() == 88 && (head[20].toInt() and 2) == 0)
        }
        if (!valid || source.request(MAX_BYTES + 1L)) return null
        return source.readByteArray().takeIf { length == -1L || it.size.toLong() == length }
    }

    fun scale(w: Int, h: Int, avatar: Boolean): Double {
        val side = if (avatar) 160.0 else 720.0
        val area = if (avatar) 160.0*160 else 640.0*360
        return min(side/max(w,h), sqrt(area/w/h))
    }

    fun sample(w: Int, h: Int, avatar: Boolean): Int {
        if (w !in 1..8192 || h !in 1..8192 || w.toLong()*h > 24_000_000L) return 0
        var n = 1
        while (scale((w+n-1)/n, (h+n-1)/n, avatar) < 0.5) n *= 2
        return n
    }
}
