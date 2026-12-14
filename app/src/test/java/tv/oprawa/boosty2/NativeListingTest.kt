package tv.oprawa.boosty2

import org.junit.Assert.*
import org.junit.Test

/** Only synthetic rows and URL construction. No client, transport or Android runtime. */
class NativeListingTest {
    private val author = "/Example.name-1_2"
    private val uuid = "00000000-0000-0000-0000-000000000001"
    private val path = "$author/posts/$uuid"
    private val listing = NativeListing()
    private val sample = "https://fixture.okcdn.ru/temporary-media"
    private val artwork = "https://images.boosty.to/image/fixture-art"

    private fun item(n: Int = 1, video: Boolean = true): FeedItem {
        val route = "$author/posts/00000000-0000-0000-0000-" + n.toString().padStart(12,'0')
        val entry = Library.Entry(route, "Synthetic title", "Synthetic author", 0, 0)
        val choices = if (video) listOf(PlaybackPolicy().apply { add("hls",sample) }) else emptyList()
        return FeedItem(entry,video,artwork,artwork,choices)
    }

    @Test fun laterPagesReplaceDuplicatesInPlaceAndRemoveOldPlaybackChoices() {
        listing.reset(1)
        assertEquals("empty",listing.state)
        val original = item()
        val second = item(2)
        listing.append(FeedPage(listOf(original,second),"page-2"),10)
        assertSame(original,listing.fresh(path,11))
        assertEquals("ready",listing.state)
        assertEquals("page-2",listing.next)
        val replacement = item(video=false)
        val third = item(3)
        listing.append(FeedPage(listOf(third,replacement),null),20)
        assertEquals(listOf(replacement,second,third),listing.items)
        assertTrue(requireNotNull(listing.fresh(path,21)).sources.isEmpty())
        assertNull(listing.next)
        assertEquals("end",listing.state)
    }

    @Test fun videosCanStartOnALaterPageAndDisappearWhenAccessChanges() {
        listing.reset(3)
        listing.append(FeedPage(listOf(item(2,false)),"more"),100)
        assertTrue(listing.items.isEmpty())
        assertEquals("more",listing.next)
        assertEquals("continue",listing.state)
        val first = item()
        listing.append(FeedPage(listOf(first,item(3,false)),"last"),200)
        assertEquals(listOf(first),listing.items)
        listing.append(FeedPage(listOf(item(video=false)),null),300)
        assertNull(listing.fresh(path,301))
        assertEquals("empty",listing.state)
    }

    @Test fun lookupRequiresAnExactPathAndExpiresWithoutSlidingOnReadsOrPagination() {
        listing.reset(1)
        val first = item()
        listing.append(FeedPage(listOf(first),"next"),1000)
        assertNull(listing.fresh(path,999))
        assertNull(listing.fresh("$path/",1000))
        assertNull(listing.fresh("/other/posts/$uuid",1000))
        assertSame(first,listing.fresh(path,1000))
        listing.append(FeedPage(listOf(item(2)),null),90_000)
        assertSame(first,listing.fresh(path,91_000))
        assertNull(listing.fresh(path,91_001))
    }

    @Test fun resetDropsPreviousOffersCursorsAndVideoFilter() {
        listing.reset(3)
        listing.append(FeedPage(listOf(item()),"again"),0)
        listing.reset(1)
        assertNull(listing.fresh(path,1))
        assertTrue(listing.items.isEmpty())
        assertNull(listing.next)
        val text = item(2,false)
        listing.append(FeedPage(listOf(text),"again"),100_000)
        assertEquals(listOf(text),listing.items)
        assertEquals("again",listing.next)
        assertSame(text,listing.fresh(text.entry.path,100_001))
    }

    @Test fun repeatedOffsetsAndLongChainsCannotContinueIndefinitely() {
        listing.reset(1)
        for (next in listOf("a","b","a")) listing.append(FeedPage(listOf(item()),next),0)
        assertNull(listing.next)
        assertEquals("end",listing.state)
        listing.reset(3)
        repeat(48) { listing.append(FeedPage(emptyList(),"page$it"),0) }
        assertEquals("page47",listing.next)
        listing.append(FeedPage(emptyList(),"over"),0)
        assertNull(listing.next)
    }

    @Test fun rowLimitStillAllowsAnExistingVideoToBeRevoked() {
        listing.reset(1)
        listing.append(FeedPage((1..121).map { item(it) },"too-many"),0)
        assertEquals(120,listing.items.size)
        assertNull(listing.next)
        assertNull(listing.fresh(item(121).entry.path,1))
        listing.append(FeedPage(listOf(item(video=false)),null),2)
        assertTrue(requireNotNull(listing.fresh(path,3)).sources.isEmpty())
    }

    @Test fun printableStateDoesNotExposeMetadataPlaybackOrPagingValues() {
        val row = item()
        assertTrue(row.sources.single().sources.containsValue(sample))
        val page = FeedPage(listOf(row),"private-fixture-offset")
        listing.reset(1)
        listing.append(page,0)
        for (s in listOf(listing.toString(),page.toString(),listing.items.toString(),row.toString())) {
            for (field in listOf(sample,artwork,path,row.entry.title,row.entry.author,requireNotNull(page.next)))
                assertFalse(s.contains(field))
        }
    }

    @Test fun eachSectionUsesAFixedHttpsRouteAndCannotChangeTheHost() {
        val routes = mapOf(1 to "/v1/feed/post/", 2 to "/v1/user/subscriptions", 3 to "/v1/feed/post/",
            8 to "/v1/blog$author/post/", 9 to "/v1/blog$author/post/$uuid")
        for ((section,expected) in routes) {
            val route = when (section) {
                8 -> author
                9 -> path
                else -> ""
            }
            val url = requireNotNull(FeedRoutes.url(section,route,null))
            assertEquals("https",url.scheme)
            assertEquals("api.boosty.to",url.host)
            assertEquals(443,url.port)
            assertEquals("",url.username)
            assertEquals("",url.password)
            assertEquals(expected,url.encodedPath)
            assertNull(url.fragment)
            if (section in 1..3) {
                assertNull(FeedRoutes.url(section,"https://other.invalid/admin",null))
                assertNull(FeedRoutes.url(section,author,null))
            }
        }
        assertNull(FeedRoutes.url(7,author,null))
    }

    @Test fun cursorIsExactlyOneQueryValueAndCannotOverrideLimits() {
        val cursor = "x+/=%2F&limit=1&offset=2#frag?//other.invalid Ю"
        for (section in listOf(1,2,3,8)) {
            val url = requireNotNull(FeedRoutes.url(section,if (section==8) author else "",cursor))
            assertEquals("api.boosty.to",url.host)
            assertEquals(listOf(cursor),url.queryParameterValues("offset"))
            assertEquals(listOf(if (section==2) "100" else "10"),url.queryParameterValues("limit"))
            assertNull(url.fragment)
        }
        val subs = requireNotNull(FeedRoutes.url(2,"","100"))
        assertEquals("/v1/user/subscriptions",subs.encodedPath)
        assertEquals(listOf("100"),subs.queryParameterValues("offset"))
        assertEquals("true",subs.queryParameter("with_follow"))
        assertNull(FeedRoutes.url(9,path,"100"))
        for (section in listOf(1,2,3,8)) {
            val route = if (section==8) author else ""
            assertNotNull(FeedRoutes.url(section,route,"a".repeat(2048)))
            for (bad in listOf("", " ", "x\n", "a\u0000b", "a".repeat(2049)))
                assertNull(FeedRoutes.url(section,route,bad))
        }
    }

    @Test fun pathsCannotSupplyAuthorityTraversalExtraSegmentsOrQuery() {
        val longest = "/" + "x".repeat(160)
        assertNotNull(FeedRoutes.url(8,longest,null))
        assertNotNull(FeedRoutes.url(9,"$longest/posts/$uuid",null))
        for (bad in listOf("", "/", "/.", "/..", "/app", "/login", "/clip.mp4", "/a/b", "/%2e%2e", "/a%2Fb", "/a\\b", "//bad.invalid",
            "https://bad.invalid/x", "/a@bad.invalid", "/x?offset=y", "/x#anchor", "/x\n", "/"+"a".repeat(161))) {
            assertNull(FeedRoutes.url(8,bad,null))
            assertNull(FeedRoutes.url(9,"$bad/posts/$uuid",null))
        }
        assertNull(FeedRoutes.url(8,path,null))
        for (bad in listOf(author, "$author/posts/not-a-uuid", "$path/", "$path#frag", "$path?q=1", "$path/../admin"))
            assertNull(FeedRoutes.url(9,bad,null))
    }
}
