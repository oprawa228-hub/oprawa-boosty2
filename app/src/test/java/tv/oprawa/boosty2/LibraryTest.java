package tv.oprawa.boosty2;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LibraryTest {
    private static final String AUTHOR = "/artist-1.Art_2";
    private static final String POST = AUTHOR + "/posts/12345678-9abc-4def-8123-456789ABCDEF";

    private static Library.Entry entry(String path) {
        return new Library.Entry(path, "Название", "Автор", 42, 100);
    }

    @Test public void keepsOnlyCanonicalPaths() {
        assertEquals(AUTHOR, entry(AUTHOR + "/?locale=ru_RU#top").path);
        assertEquals(POST, entry(POST + "?ref=feed#comments").path);
        assertEquals(POST, entry(POST + "/#comments?ref=feed").path);
        assertEquals(POST, entry(POST).path);
    }

    @Test public void rejectsExternalMalformedAndUnsupportedPaths() {
        for (String path : new String[]{null, "", "/", "artist", "https://boosty.to/artist",
                "//example.org", "/../artist", "/artist%2fother", "/artist\\other",
                AUTHOR + "/media/video", AUTHOR + "/posts/invalid", POST + "/extra",
                POST.substring(0, POST.length() - 1), "/" + "a".repeat(161)}) {
            assertEquals(path, "", entry(path).path);
        }
    }

    @Test public void reservedAndMediaPathsCannotBecomeAuthorsOrPosts() {
        for (String name : new String[]{".", "..", "app", "API", "Auth", "oauth", "LOGIN",
                "logout", "register", "settings", "sample.M3U8", "sample.mpd", "sample.mp4",
                "sample.webm", "segment.ts", "chunk.m4s"}) {
            assertEquals(name, "", entry("/" + name + "?ref=feed").path);
            assertEquals(name, "", entry("/" + name + POST.substring(AUTHOR.length())).path);
        }
    }

    @Test public void labelsDropLinksAndCollapseWhitespaceAndControlCharacters() {
        Library.Entry item = new Library.Entry(POST,
                "  Первая\u00a0часть \n https://example.org/a?ref=page  \t и\u202e продолжение  ",
                "  Автор\t//example.org/page\n канала  ", 0, 0);
        assertEquals("Первая часть и продолжение", item.title);
        assertEquals("Автор канала", item.author);
        Library.Entry empty = new Library.Entry(POST, null, null, 0, 0);
        assertEquals("", empty.title);
        assertEquals("", empty.author);
    }

    @Test public void boundsBothLabelsWithoutSplittingSurrogatePairs() {
        String prefix = "я".repeat(159);
        Library.Entry item = new Library.Entry(POST, prefix + "🎬", "б".repeat(600), 0, 0);
        assertEquals(prefix, item.title);
        assertEquals("б".repeat(160), item.author);
    }

    @Test public void onlyPostsCanStorePlaybackProgress() {
        for (String path : new String[]{AUTHOR, "/app", null}) {
            assertEquals(0, entry(path).position);
            assertEquals(0, entry(path).duration);
        }
        assertEquals(42, entry(POST).position);
        assertEquals(100, entry(POST).duration);
    }

    @Test public void clampsPositionWhenDurationIsKnown() {
        Library.Entry negative = new Library.Entry(POST, "", "", -5, -12);
        assertEquals(0, negative.duration);
        assertEquals(0, negative.position);
        assertEquals(90, new Library.Entry(POST, "", "", 92, 90).position);
        assertEquals(92, new Library.Entry(POST, "", "", 92, 0).position);
    }
}
