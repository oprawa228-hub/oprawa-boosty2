package tv.oprawa.boosty2

import org.junit.Assert.*
import org.junit.Test

/** E15-shaped synthetic responses. No client, sign-in or playback is involved. */
class LiveStatusTest {
    private val path = "/Example.blog_1-2"
    private val url = "https://fixture.okcdn.ru/lab"
    private val hls = """{"type":"live_hls","url":"$url/first"}"""
    private val dash = """{"type":"live_dash","url":"$url/second"}"""
    private val stream = """{"type":"ok_stream","playerUrls":[$dash,$hls]}"""

    private fun body(online: String = "true", access: String = "true", data: String = stream,
                     id: String = "42", extra: String = "") =
        """{"id":$id,"isOnline":$online,"hasAccess":$access,"data":[$data]$extra}"""
    private fun decode(json: String, code: Int = 200) = LiveStatus.parse(path,code,json)

    @Test fun liveRouteIsFixedToASingleCanonicalAuthor() {
        val route = requireNotNull(FeedRoutes.live(path))
        assertEquals("https://api.boosty.to/v1/blog$path/video_stream",route.toString())
        assertNotNull(FeedRoutes.live("/" + "a".repeat(160)))
        for (bad in listOf("", "/", "../x", "/..", "/a/b", "/app", "/login", "/stream.mp4",
            "https://other.invalid/demo", "//other.invalid", "/x@other.invalid", "/x%2Fy", "/a\\b",
            "/x?admin=1", "/x#frag", "/x/", "/x\n", "/" + "x".repeat(161),
            "/x/posts/00000000-0000-0000-0000-000000000001")) {
            assertNull(FeedRoutes.live(bad))
            assertNull(LiveStatus.parse(bad,200,body()))
        }
    }

    @Test fun noContentIsDistinctFromHttpFailuresAndEmptySuccess() {
        val status = requireNotNull(decode("",204))
        assertFalse(status.available)
        assertTrue(status.sources.sources.isEmpty())
        assertNull(decode(body(),204))
        for (code in listOf(200,201,206,301,401,403,429,500)) {
            assertNull(decode("",code))
            if (code != 200) assertNull(decode(body(),code))
        }
    }

    @Test fun offlineScheduledAndLockedNeverExposeSources() {
        for (raw in listOf(body("false"),body("false","false"),body(access="false"),
            body("false",extra=""","isTemplate":true,"startTime":123"""))) {
            val status = requireNotNull(decode(raw))
            assertFalse(status.available)
            assertTrue(status.sources.sources.isEmpty())
        }
    }

    @Test fun identityAndLiteralBooleanFlagsAreRequiredEvenWhenSourcesExist() {
        for (wrong in listOf("0","1","\"true\"","\"false\"","null","[]","{}")) {
            assertNull(decode(body(online=wrong)))
            assertNull(decode(body(access=wrong)))
        }
        for (invalid in listOf("null","false","[]","{}","\"\"","\" \"","1e9999","\"x\\ny\""))
            assertNull(decode(body(id=invalid)))
        for (prefix in listOf("\"id\":42,", "\"isOnline\":true,", "\"hasAccess\":true,"))
            assertNull(decode(body().replace(prefix,"")))
        assertNull(decode(body(access="false",extra=""","hasAccess":true""")))
        assertNull(decode(body(online="false",extra=""","isOnline":true""")))
    }

    @Test fun explicitlyMismatchedAuthorIsRejected() {
        for (other in listOf(",\"blogUrl\":\"other\"", ""","blog":{"blogUrl":"other"}""",
            ""","user":{"blogUrl":"other"}""", ""","blogUrl":true"""))
            assertNull(decode(body(extra=other)))
        assertTrue(requireNotNull(decode(body(extra=""","blog":{"blogUrl":"Example.blog_1-2"}"""))).available)
    }

    @Test fun authorizedLiveEdgePrefersHlsAndAllowsDash() {
        val status = requireNotNull(decode(body(id="\"fixture-stream\"")))
        assertTrue(status.available)
        assertEquals(mapOf(PlaybackPolicy.HLS to "$url/first",PlaybackPolicy.DASH to "$url/second"),
            status.sources.sources)
        assertEquals(PlaybackPolicy.HLS,status.sources.choose(PlaybackPolicy.AUTO,0))
        assertEquals(PlaybackPolicy.DASH,status.sources.choose(PlaybackPolicy.AUTO,PlaybackPolicy.HLS))
        for (field in listOf(path,url,"fixture-stream","playerUrls")) assertFalse(status.toString().contains(field))
    }

    @Test fun recognizedStreamWithNoCompatibleEdgeCanUseTheSiteOnly() {
        val archived = stream.replace("ok_stream","ok_video")
        val invalid = """{"type":"ok_stream","isInvalid":true,"playerUrls":[$hls]}"""
        val copies = listOf("live_playback_hls","live_playback_dash","live_ondemand_hls","live_cmaf",
            "ondemand_hls","hls","dash","hd","unknown").joinToString(",") { hls.replace("live_hls",it) }
        val incompatible = """{"type":"ok_stream","playerUrls":[$copies]}"""
        for (raw in listOf(body(data=""),body(data=archived),body(data=invalid),body(data=incompatible),
            body(data="null,{},1",extra=""","teaser":[$stream]"""),
            """{"id":42,"isOnline":true,"hasAccess":true}""")) {
            val result = requireNotNull(decode(raw))
            assertTrue(result.available)
            assertTrue(result.sources.sources.isEmpty())
        }
    }

    @Test fun badOffersCannotSpoofACdnOrReplaceAValidChoice() {
        val unsafe = listOf("http://fixture.okcdn.ru/item","https://fixture.okcdn.ru.other.invalid/item",
            "https://other.invalid@fixture.okcdn.ru/item","https://fixture.okcdn.ru:80/item",
            "https://fixture.okcdn.ru/item#part","https://127.0.0.1/item","file:///item",url+"x".repeat(12288))
            .joinToString(",") { """{"type":"live_hls","url":"$it"}""" }
        val bad = """{"type":"ok_stream","playerUrls":[1,null,{},$unsafe,{"type":"live_hls","url":false}]}"""
        assertTrue(requireNotNull(decode(body(data=bad))).sources.sources.isEmpty())
        val valid = """{"type":"ok_stream","playerUrls":[$hls]}"""
        val second = valid.replace("first","later")
        val choice = requireNotNull(decode(body(data="$bad,$valid,$second")))
        assertEquals(mapOf(PlaybackPolicy.HLS to "$url/first"),choice.sources.sources)
    }

    @Test fun invalidShapesAndOversizedInputReturnNoStatus() {
        for (raw in listOf("null","[]","{}","not json","{","{'id':1}",body()+"{}",
            body().dropLast(1),body()+" ".repeat(LiveStatus.LIMIT),
            """{"id":42,"isOnline":true,"hasAccess":true,"data":{}}"""))
            assertNull(decode(raw))
    }
}
