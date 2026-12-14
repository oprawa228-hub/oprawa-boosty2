package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;

public class DestinationsTest {
    @Test public void opensAuthors() {
        for (String slug : new String[]{"comedy", "a-1", "hi_there", "name.art"})
            assertEquals("https://boosty.to/" + slug + "?locale=ru_RU", Destinations.fromInput(" @" + slug + " "));
    }

    @Test public void supportsRussianAndExistingUrlParameters() {
        assertEquals("https://boosty.to/test/media/video?locale=ru_RU", Destinations.fromInput("boosty.to/test/media/video"));
        assertEquals("https://boosty.to/app/feed?locale=ru_RU", Destinations.FEED);
        assertEquals("https://boosty.to/app/settings/subscriptions?locale=ru_RU", Destinations.FOLLOWING);
    }

    @Test public void opensPosts() {
        String path = "boosty.to/example/posts/test?locale=ru_RU#bottom";
        assertEquals("https://" + path, Destinations.fromInput(path));
        assertEquals("https://" + path, Destinations.fromInput("https://" + path));
    }

    @Test public void preventsExternalLinksInAuthorDialog() {
        for (String url : new String[]{"", ".","..","@", "https://boosty.to:443/hi",
                "https://boosty.to@other.site/", "https://other.site@boosty.to/",
                "https://boosty.to.other.site", "http://boosty.to", "content://x", "file:///test",
                "//other.site", "javascript:alert(1)", "https://boosty.to\\@other.site"})
            assertNull(url, Destinations.fromInput(url));
    }
}
