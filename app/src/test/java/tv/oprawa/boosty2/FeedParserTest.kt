package tv.oprawa.boosty2

import org.junit.Assert.*
import org.junit.Test

class FeedParserTest {
    private val id = "00000000-0000-0000-0000-000000000001"
    private val other = "00000000-0000-0000-0000-000000000002"
    private val slug = "Demo.unit-test_5"
    private val path = "/$slug/posts/$id"
    private val image = "https://images.boosty.to/image/fixture"
    private val avatar = "https://avatars.boosty.to/fixture"
    private val media = "https://fixture.okcdn.ru/sample"
    private val user = """{"blogUrl":"$slug","name":"Demo","avatarUrl":"$avatar"}"""
    private val video = """{"type":"ok_video","preview":"$image","playerUrls":[{"type":"hls","url":"$media"}]}"""

    private fun post(blocks: String = video, access: String = "true", uuid: String = id,
                     author: String = user, details: String = "") =
        """{"id":"$uuid","user":$author,"hasAccess":$access,"data":[$blocks]$details}"""
    private fun feed(rows: String, extra: String = "{}") =
        """{"data":{"posts":[$rows]},"extra":$extra}"""
    private fun single(json: String) = requireNotNull(FeedParser.parse(json,9,path)).items.single()

    @Test fun feedIncludesWrappedAndDirectRowsInOrderEvenInVideoSection() {
        val first = post()
        val text = post("""{"type":"text","content":"[\"Plain title\",null,[]]"}""", uuid = other)
        val raw = feed("""null,{},{"post":$first},$text""", """{"offset":"a+/b=","isLast":false}""")
        for (section in listOf(1,3)) {
            val page = requireNotNull(FeedParser.parse(raw,section,""))
            assertEquals("a+/b=",page.next)
            assertEquals(listOf(path,"/$slug/posts/$other"),page.items.map { it.entry.path })
            val (movie, article) = page.items
            assertEquals("Demo",movie.entry.author)
            assertEquals(avatar,movie.avatar)
            assertEquals(image,movie.cover)
            assertTrue(movie.video)
            assertEquals(media,movie.sources.single().sources[PlaybackPolicy.HLS])
            assertEquals("Plain title",article.entry.title)
            assertFalse(article.video)
            assertTrue(article.sources.isEmpty())
            for (s in listOf(page.toString(),movie.toString()))
                for (value in listOf(media,avatar,path,"a+/b=")) assertFalse(s.contains(value))
        }
    }

    @Test fun directAndWrappedPostMustMatchAuthorAndUuidExactly() {
        val raw = post(details = ",\"title\":\"  New   title  \"")
        assertEquals("New title",single(raw).entry.title)
        assertEquals(path,single("""{"data":$raw}""").entry.path)
        for (wrong in listOf("", "/$slug", "/else/posts/$id","/$slug/posts/$other","$path/","$path?q=1","$path#top"))
            assertNull(FeedParser.parse(raw,9,wrong))
        assertNull(FeedParser.parse(post(details = ""","blog":{"blogUrl":"else"}"""),9,path))
        assertNull(FeedParser.parse(post(uuid = "bad-id"),9,path))
        assertNull(FeedParser.parse(feed(post(uuid = "x".repeat(36))),1,""))
    }

    @Test fun authorRowsMatchRequestedPathAndMayUseBlogOwnerMetadata() {
        val blog = ""","blog":{"blogUrl":"$slug","owner":{"name":"Blog owner","avatarUrl":"$avatar"}}"""
        val row = post(author = "null",details = blog)
        val wrong = post(author = """{"blogUrl":"else"}""")
        val response = """{"data":[$wrong,$row],"extra":{"offset":"opaque","isLast":true}}"""
        val page = requireNotNull(FeedParser.parse(response,8,"/$slug"))
        assertNull(page.next)
        assertEquals(path,page.items.single().entry.path)
        assertEquals("Blog owner",page.items.single().entry.author)
        assertEquals(avatar,page.items.single().avatar)
        for (p in listOf("",path,"/missing","/$slug/","/$slug?x=1"))
            assertNull(FeedParser.parse(response,8,p))
    }

    @Test fun subscriptionsAcceptAllLibrarySlugsButIgnoreReservedAndMalformedRoutes() {
        val long = "a".repeat(160)
        val rows = listOf(slug,slug,long,"x","x/y","api","app","..","name.mp4","x?q","x#frag","$long-")
            .joinToString(",") { """{"blog":{"blogUrl":"$it","owner":{"name":"Shown","avatarUrl":"$avatar"}}}""" }
        val raw = """{"data":[$rows,{"blog":{"blogUrl":"y","title":"Blog Y"}}],"extra":{"offset":42}}"""
        val page = requireNotNull(FeedParser.parse(raw,2,""))
        assertEquals("42",page.next)
        assertEquals(listOf("/$slug","/$long","/x","/y"),page.items.map { it.entry.path })
        assertEquals("Shown",page.items.first().entry.title)
        assertEquals(avatar,page.items.first().avatar)
        assertEquals("Blog Y",page.items.last().entry.title)
        assertTrue(page.items.all { !it.video && it.sources.isEmpty() && it.cover.isEmpty() })
    }

    @Test fun onlyExplicitBooleanAccessAllowsContentAndTeasersNeverSupplyVideo() {
        val hidden = """{"type":"text","content":"not public"},$video"""
        val teaser = ""","teaser":[{"type":"text","content":"Announced"},{"type":"image","url":"$image-public"},$video]"""
        for (value in listOf("false","null","1","\"true\"","{}", "[]", "absent")) {
            val raw = post(hidden,value,details=teaser).replace("\"hasAccess\":absent,","")
            val item = single(raw)
            assertFalse(item.video)
            assertTrue(item.sources.isEmpty())
            assertEquals("Announced",item.entry.title)
            assertEquals("$image-public",item.cover)
        }
        val none = single(post(hidden,"false"))
        assertTrue(none.cover.isEmpty())
        assertFalse(none.entry.title.contains("not public"))
        val teaserOnly = single(post("",details=teaser))
        assertFalse(teaserOnly.video)
        assertTrue(teaserOnly.sources.isEmpty())
    }

    @Test fun duplicateLockedCopyCannotLeaveAnEarlierVideoPlayable() {
        val locked = post(access="false")
        val available = post()
        val text = post("""{"type":"text","content":"not public"}""")
        for (rows in listOf("$available,$locked","$locked,$available","$locked,$text","$text,$locked")) {
            val item = requireNotNull(FeedParser.parse(feed(rows),1,"")).items.single()
            assertFalse(item.video)
            assertTrue(item.sources.isEmpty())
            assertFalse(item.entry.title.contains("not public"))
        }
    }

    @Test fun videoPreviewBeatsImageWhileBadPreviewFallsBackToDefault() {
        val fallback = """{"type":"ok_video","preview":"https://bad.invalid/x","defaultPreview":"$image-default"}"""
        val poster = """{"type":"image","url":"$image-poster"}"""
        val item = single(post("$poster,$fallback"))
        assertEquals("$image-default",item.cover)
        assertTrue(item.video)
        assertTrue(item.sources.isEmpty())
        assertEquals("$image-poster",single(post(poster)).cover)
        val untrusted = """{"blogUrl":"$slug","avatarUrl":"https://unrelated.invalid/x"}"""
        val invalid = single(post("""{"type":"image","url":"$image.mp4"}""",author=untrusted))
        assertTrue(invalid.avatar.isEmpty())
        assertTrue(invalid.cover.isEmpty())
    }

    @Test fun nullableInvalidFlagIsSupportedButMalformedFlagsAreRejected() {
        fun flagged(value: String) = single(post(video.replaceFirst("{", """{"isInvalid":$value,""")))
        assertEquals(1,flagged("null").sources.size)
        assertTrue(flagged("false").video)
        assertFalse(flagged("true").video)
        assertFalse(flagged("\"false\"").video)
    }

    @Test fun incompatibleSourcesAndInvalidBlocksDoNotAffectOtherVideos() {
        val bad = """{"type":"ok_video","isInvalid":true,"playerUrls":[{"type":"hd","url":"$media"}]}"""
        val choices = """{"type":"ok_video","playerUrls":[null,{"type":"hd","url":"https://else.invalid/x"},
            {"type":1,"url":"$media"},{"type":"unknown","url":"$media"},{"type":"low","url":"$media/2"}]}"""
        val item = single(post("$bad,null,42,$video,$choices"))
        assertEquals(2,item.sources.size)
        assertEquals(setOf(PlaybackPolicy.HLS),item.sources.first().sources.keys)
        assertEquals(mapOf(360 to "$media/2"),item.sources.last().sources)
        assertFalse(single(post(bad)).video)
        assertEquals(16,single(post(List(18) {video}.joinToString(","))).sources.size)
    }

    @Test fun malformedResponsesFailClosedAndEmptyPageRemainsValid() {
        for (s in listOf("", "null", "[]","{}", "{'data':{'posts':[]}}","{}{}",
            """{"data":{"posts":[null,{"post":{}},4]}}""", """{"data":{"posts":{}}}""",
            feed("")+" trailing",feed("")+" ".repeat(4*1024*1024)))
            assertNull(FeedParser.parse(s,1,""))
        assertNull(FeedParser.parse(feed(""),7,""))
        assertNull(FeedParser.parse("""{"data":[]}""",1,""))
        for (offset in listOf("null","false","[]","{}","\"\"","\"line\\nbreak\"","\""+"x".repeat(1025)+"\"")) {
            val empty = requireNotNull(FeedParser.parse(feed("", """{"offset":$offset}"""),1,""))
            assertTrue(empty.items.isEmpty())
            assertNull(empty.next)
        }
    }

    @Test fun boundsRowsAndLabels() {
        val label = "x".repeat(300)
        val rows = (1..130).joinToString(",") { """{"blog":{"blogUrl":"test_$it","title":"$label"}}""" }
        val items = requireNotNull(FeedParser.parse("""{"data":[$rows]}""",2,"")).items
        assertEquals(120,items.size)
        assertEquals(160,items.first().entry.title.length)
    }
}
