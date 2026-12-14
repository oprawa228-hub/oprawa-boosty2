package tv.oprawa.boosty2

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ArtworkTest {
    private val base = "https://images.boosty.to/image/fixture"

    @Test fun permitsThumbnailHostsAndChecksRelativeRedirectDestinations() {
        assertEquals(base, ArtworkPolicy.address(base))
        assertEquals("https://images.boosty.to/small", ArtworkPolicy.address("/small", base))
        for (host in listOf("boostycdn.com", "img.boostycdn.com", "avatars.boosty.to",
            "i.mycdn.me", "i2.okcdn.ru", "img-01.okcdn.ru", "static.boosty.to")) {
            val url = "https://$host:443/x.webp?w=480"
            assertEquals(url, ArtworkPolicy.address(url, base))
        }
        assertNull(ArtworkPolicy.address("//elsewhere.invalid/file.png", base))
        assertNull(ArtworkPolicy.address("http://images.boosty.to/img", base))
    }

    @Test fun refusesUntrustedDomainsCredentialsNonImageRoutesAndHugeStrings() {
        for (url in listOf("", "http://images.boosty.to/img", "file:///image",
            "https://api.boosty.to/data", "https://boosty.to/app/settings",
            "https://boosty.to/images/../app/settings", "https://boosty.to/image/%2E%2e/app",
            "https://boosty.to/image/%5capp", "https://boosty.to/image/%00",
            "https://okcdn.ru.other.invalid/image.jpg", "https://fakeokcdn.ru/image.png",
            "https://video.boosty.to/sample", "https://images.boosty.to:8080/photo",
            "https://images.boosty.to.other.invalid/x.jpg", "https://fakeboostycdn.com/a",
            "https://unused@images.boosty.to/img", "https://images.boosty.to@other.invalid/img",
            "https://images.boosty.to\\@other.invalid/img", "$base\n", "$base#section",
            "$base.MP4?mode=demo", "$base.%6d3u8", "$base.mpd", "$base.ts", "$base.webm",
            "$base.svg", "$base?session=fixture", "$base?%61ccess_token=fixture",
            "$base?" + "x".repeat(9000))) assertNull(url.take(55), ArtworkPolicy.address(url))
    }

    private fun bytes(vararg head: Int) = ByteArray(32) { (head.getOrNull(it) ?: 0).toByte() }
    private fun check(data:ByteArray, type:String, length:Long = -1) =
        ArtworkPolicy.read(Buffer().write(data), type, length)

    @Test fun requiresConsistentMimeAndStillImageHeader() {
        val jpeg = bytes(255,216,255,224)
        val png = bytes(137,80,78,71,13,10,26,10)
        val webp = "RIFF....WEBPVP8X....".toByteArray() + ByteArray(12)
        assertArrayEquals(jpeg, check(jpeg,"image/jpeg"))
        assertArrayEquals(png, check(png,"image/png",32))
        assertArrayEquals(webp, check(webp,"image/webp"))
        webp[20]=2
        assertNull(check(webp,"image/webp"))
        assertNull(check(jpeg,"image/png"))
        assertNull(check(jpeg,"video/mp4"))
        assertNull(check(jpeg,"image/svg+xml"))
        assertNull(check("....ftypisom".toByteArray() + ByteArray(32),"image/jpeg"))
        assertNull(check(byteArrayOf(1,2,3),"image/jpeg"))
    }

    @Test fun limitsBothDeclaredAndStreamingBodyLength() {
        val jpeg = bytes(255,216,255)
        assertNull(check(jpeg,"image/jpeg", Long.MAX_VALUE))
        assertNull(check(jpeg,"image/jpeg", 0))
        assertNull(check(jpeg,"image/jpeg", 44))
        assertNull(check(jpeg.copyOf(ArtworkPolicy.MAX_BYTES+1),"image/jpeg"))
        assertEquals(ArtworkPolicy.MAX_BYTES,
            check(jpeg.copyOf(ArtworkPolicy.MAX_BYTES),"image/jpeg")?.size)
    }

    @Test fun samplingPreservesSmallImagesAndCapsDecodeMemoryBeforeAllocation() {
        assertEquals(1,ArtworkPolicy.sample(128,128,true))
        assertEquals(1,ArtworkPolicy.sample(640,360,false))
        assertEquals(0,ArtworkPolicy.sample(8192,8192,false))
        assertEquals(0,ArtworkPolicy.sample(-1,720,false))
        assertEquals(0,ArtworkPolicy.sample(Int.MAX_VALUE,2048,false))
        for ((w,h) in listOf(3840 to 2160, 1000 to 3000, 4095 to 4095, 8000 to 10)) {
            for (avatar in listOf(true,false)) {
                val n=ArtworkPolicy.sample(w,h,avatar)
                assertTrue(n > 0 && n and (n-1) == 0)
                val pixels=((w+n-1)/n)*((h+n-1)/n)
                assertTrue(pixels <= if (avatar) 160*160*4 else 640*360*4)
            }
        }
    }

    @Test fun failedThumbnailsDoNotRetryEveryDraw() {
        val cooldown = ArtworkFailures()
        assertFalse(cooldown.blocked(base,0))
        cooldown.record(base,5000)
        assertTrue(cooldown.blocked(base,64999))
        assertFalse(cooldown.blocked("$base/other",5050))
        assertFalse(cooldown.blocked(base,65000))
        cooldown.record(base,70000)
        cooldown.clear()
        assertFalse(cooldown.blocked(base,70001))
    }
}
