package tv.oprawa.boosty2;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

/** Synthetic values only. These tests do not connect to any server. */
public class DownloadPolicyTest {
    private static final String BASE = "https://boosty.to/files/";
    private static final String FILE = BASE + "example.mp4";

    private static void rejected(String url, String disposition, String mime) {
        DownloadPolicy result = DownloadPolicy.check(url, disposition, mime);
        assertFalse(result.allowed());
        assertEquals("", result.name);
        assertEquals("", result.extension);
        assertEquals("", result.mime);
        assertFalse(result.reason.contains("://"));
    }

    @Test public void acceptsOnlyRecognizedFilesAndCompatibleMimeTypes() {
        String[][] cases = {
                {FILE, "video/mp4; codecs=avc1", "mp4"},
                {"https://files.boosty.to/movie.M4V?download=1", "video/mp4", "m4v"},
                {"https://boostycdn.com/movie.MKV", "application/octet-stream", "mkv"},
                {"https://video.static.boostycdn.com/movie.webm?attachment=true&locale=ru_RU", "video/webm", "webm"}
        };
        for (String[] row : cases) {
            DownloadPolicy result = DownloadPolicy.check(row[0], null, row[1]);
            assertTrue(result.allowed());
            assertEquals(row[2], result.extension);
            assertEquals(result.name, DownloadPolicy.displayName(result.name));
            assertFalse(result.name.contains("?"));
            assertFalse(result.name.contains("/"));
        }
    }

    @Test public void readsAttachmentAndUtf8NamesWithoutKeepingTheAddress() {
        String header = "attachment; filename=\"demo.mp4\"; filename*=UTF-8''%D0%A2%D0%B5%D1%81%D1%82%201.mp4";
        DownloadPolicy file = DownloadPolicy.check(BASE + "download", header, "application/octet-stream");
        assertTrue(file.allowed());
        assertEquals("Тест 1.mp4", file.name);
        assertEquals("video/mp4", file.mime);
        assertEquals("Запись 2.webm", DownloadPolicy.check(BASE + "demo.webm",
                "attachment; filename=\"Запись 2.webm\"", null).name);
    }

    @Test public void rejectsForeignAmbiguousAndCredentialBearingOrigins() {
        for (String url : new String[]{null, "", "//boosty.to/clip.mp4", "http://boosty.to/clip.mp4",
                "https://boosty.to.example.org/clip.mp4", "https://notboosty.to/clip.mp4",
                "https://boostycdn.com.example.org/clip.mp4", "https://example.org@boosty.to/clip.mp4",
                "https://boosty.to@example.org/clip.mp4", "https://boosty.to:443/clip.mp4",
                "https://boosty.to./clip.mp4", "https://boosty.to\\@example.org/clip.mp4",
                "data:video/mp4;base64,AAAA", "blob:" + FILE, "content://downloads/all_downloads/1"}) {
            rejected(url, null, "video/mp4");
        }
    }

    @Test public void rejectsAccessParametersAndEncodedSeparators() {
        for (String suffix : new String[]{"?token=example", "?signature=example", "?download=1&code=x",
                "?filename=demo.mp4", "#fragment", "\r\n", "?download=%0A"}) {
            rejected(FILE + suffix, null, "video/mp4");
        }
        for (String path : new String[]{"../clip.mp4", "%2E%2e/clip.mp4", "dir%2Fclip.mp4",
                "dir%5Cclip.mp4", "dir%252fclip.mp4", "a%00.mp4", "a%0A.mp4", "a%E2%80%AE.mp4",
                "a%3Ftoken%3Ddemo.mp4", "session/clip.mp4"}) rejected(BASE + path, null, "video/mp4");
    }

    @Test public void rejectsPlaylistsAndSegmentsEvenWithMisleadingFileNames() {
        for (String path : new String[]{"video.m3u8", "video.mpd", "video.ts", "chunk.m4s",
                "video.m3u8.mp4", "hls/seg.mp4", "DASH/clip.mp4", "manifest/track.mp4",
                "playlist/stream.mp4", "clip.exe", "clip.mp4.html"}) {
            rejected(BASE + path, "attachment; filename=demo.mp4", "video/mp4");
        }
        for (String type : new String[]{"application/x-mpegURL", "application/vnd.apple.mpegurl",
                "application/dash+xml", "video/webm", "text/html", "application/javascript",
                "video/mp4\r\nHeader: other"}) rejected(FILE, null, type);
        rejected(BASE + "endpoint", null, "video/mp4");
    }

    @Test public void rejectsMalformedOrMismatchedDisposition() {
        for (String value : new String[]{"inline; filename=clip.mp4",
                "attachment; filename=../../clip.mp4", "attachment; filename=clip.mp4\r\nOther: x",
                "attachment; filename=demo.webm", "attachment; filename=demo.exe",
                "attachment; filename=one.mp4; filename=two.mp4",
                "attachment; filename=demo.mp4; filename*=UTF-8''test.mkv",
                "attachment; filename*=UTF-8''..%2Fdemo.mp4", "attachment; filename*=UTF-8''%ZZ.mp4",
                "attachment; filename=\"clip\u202E.mp4\""}) rejected(FILE, value, "video/mp4");
    }

    @Test public void listingNeverDisplaysAnAddress() {
        assertEquals("Локальный файл", DownloadPolicy.displayName(FILE));
        assertEquals("Локальный файл", DownloadPolicy.displayName("content://downloads/123"));
        assertEquals("Локальный файл", DownloadPolicy.displayName(null));
        DownloadPolicy file = DownloadPolicy.check(BASE + "a".repeat(155) + ".mp4", "attachment", null);
        assertTrue(file.name.length() <= 96);
        assertEquals(file.name, DownloadPolicy.displayName(file.name));
    }

    @Test public void checksContainerHeaderBeforeOpeningTheLocalFile() {
        byte[] mp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] ebml = new byte[]{0x1a, 0x45, (byte) 0xdf, (byte) 0xa3, 0, 0, 0, 0, 0, 0, 0, 0};
        assertTrue(DownloadPolicy.hasVideoHeader("clip.M4V", mp4));
        assertTrue(DownloadPolicy.hasVideoHeader("clip.mp4", mp4));
        assertTrue(DownloadPolicy.hasVideoHeader("clip.webm", ebml));
        assertTrue(DownloadPolicy.hasVideoHeader("clip.mkv", ebml));
        assertFalse(DownloadPolicy.hasVideoHeader("clip.webm", mp4));
        assertFalse(DownloadPolicy.hasVideoHeader("clip.mp4", ebml));
        assertFalse(DownloadPolicy.hasVideoHeader("clip.mp4", "<html>Sign in</html>".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(DownloadPolicy.hasVideoHeader("clip.mp4", new byte[2]));
    }
}
