package tv.oprawa.boosty2

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import com.google.gson.JsonParser
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Read-only endpoints. No caller-supplied host, redirects, web headers or persistent response cache. */
internal object FeedRoutes {
    fun live(path: String): HttpUrl? {
        if (path.length !in 2..161 || path.indexOf('/', 1) >= 0 ||
            Library.Entry(path, "", "", 0, 0).path != path) return null
        return HttpUrl.Builder().scheme("https").host("api.boosty.to")
            .addPathSegments("v1/blog").addPathSegment(path.substring(1))
            .addPathSegment("video_stream").build()
    }

    fun url(section: Int, path: String, cursor: String?): HttpUrl? {
        val b = HttpUrl.Builder().scheme("https").host("api.boosty.to").addPathSegment("v1")
        if (cursor != null && (cursor.isBlank() || cursor.length > 2048 || cursor.any { it.isISOControl() })) return null
        if (section == 8 || section == 9) {
            if (path.isEmpty() || path.length > 205 || (section == 9) != path.contains("/posts/") ||
                Library.Entry(path,"","",0,0).path != path) return null
            val slug = path.substring(1).substringBefore('/')
            b.addPathSegment("blog").addPathSegment(slug).addPathSegment("post")
            if (section == 9) {
                if (cursor != null) return null
                b.addPathSegment(path.substringAfterLast('/'))
            }
        } else if (path.isNotEmpty()) return null
        else if (section == 1 || section == 3) {
            b.addPathSegment("feed").addPathSegment("post")
        } else if (section == 2) {
            b.addPathSegments("user/subscriptions").addQueryParameter("limit","100")
                .addQueryParameter("with_follow","true")
            if (cursor != null) b.addQueryParameter("offset",cursor)
            return b.build()
        } else return null
        if (section != 9) {
            b.addPathSegment("").addQueryParameter("limit","10")
                .addQueryParameter(if (section == 8) "is_only_allowed" else "only_allowed","false")
                .addQueryParameter("only_bought","false")
            if (cursor != null) b.addQueryParameter("offset",cursor)
        }
        return b.addQueryParameter("comments_limit","0").addQueryParameter("reply_limit","0").build()
    }
}

/** Every call is scoped to the current sign-in in this app's own Boosty cookie jar. */
internal class FeedClient {
    fun interface Receiver { fun accept(page: FeedPage?) }
    fun interface LiveReceiver { fun accept(status: LiveStatus?) }
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val active = AtomicReference<Call?>()
    @Volatile private var version = 0L
    private val http = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(5,TimeUnit.SECONDS).callTimeout(10,TimeUnit.SECONDS).build()

    fun cancel() {
        version++
        active.getAndSet(null)?.cancel()
        handler.removeCallbacksAndMessages(null)
    }
    fun close() { cancel(); executor.shutdownNow() }

    fun read(section: Int, path: String, cursor: String?, receiver: Receiver) {
        enqueue({ FeedRoutes.url(section,path,cursor) }, LIMIT, receiver::accept) { code, body ->
            if (code == 204) null else FeedParser.parse(body,section,path)
        }
    }

    fun readLive(path: String, receiver: LiveReceiver) {
        enqueue({ FeedRoutes.live(path) }, LiveStatus.LIMIT.toLong(), receiver::accept) { code, body ->
            LiveStatus.parse(path,code,body)
        }
    }

    private fun <T> enqueue(endpoint: () -> HttpUrl?, limit: Long, receive: (T?) -> Unit,
                            decode: (Int, String) -> T?) {
        cancel()
        val seq = version
        executor.execute {
            if (seq != version) return@execute
            val result = try {
                endpoint()?.let { request(it,limit,seq,decode) }
            } catch (_: IOException) { null } catch (_: RuntimeException) { null }
            if (seq == version) handler.post { if (seq == version) receive(result) }
        }
    }

    private fun <T> request(endpoint: HttpUrl, limit: Long, seq: Long,
                            decode: (Int, String) -> T?): T? {
        val jar = CookieManager.getInstance()
        val access = currentAccess(jar) ?: return null
        val req = Request.Builder().url(endpoint)
            .header("Accept","application/json")
            .header("User-Agent",USER_AGENT)
            .header("Authorization","Bearer " + access).build()
        val call = http.newCall(req)
        active.set(call)
        try {
            if (version != seq) return null
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                val json = if (response.code == 204) "" else {
                    val body = response.body ?: return null
                    if (body.contentType()?.subtype != "json" || body.contentLength() > limit ||
                        body.source().request(limit + 1)) return null
                    body.string()
                }
                if (version != seq) return null
                val result = decode(response.code,json)
                if (version != seq || currentAccess(jar) != access) return null
                return result
            }
        } finally { active.compareAndSet(call,null) }
    }

    private fun currentAccess(jar: CookieManager): String? {
        // Only the short-lived login for the app's own origin. Renewal belongs to Boosty.
        val encoded = jar.getCookie(Destinations.SITE)?.split(';')?.firstOrNull {
            it.trimStart().startsWith("auth=")
        }?.substringAfter('=') ?: return null
        if (encoded.length !in 3..16384) return null
        val auth = JsonParser.parseString(URLDecoder.decode(encoded,"UTF-8")).asJsonObject
        val value = auth.get("accessToken") ?: return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) return null
        return value.asString.takeIf { it.length in 1..8192 && it.all { c -> c.code in 33..126 } }
    }
    companion object {
        const val USER_AGENT = "OprawaBoosty/2.0 (Android TV)"
        private const val LIMIT = 6L * 1024 * 1024
    }
}
