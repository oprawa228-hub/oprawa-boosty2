package tv.oprawa.boosty2;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Pattern;

/** Evaluates only a file offer delivered by WebView. A decision never contains the source URI. */
final class DownloadPolicy {
    private static final String SOURCE = "Можно скачать только файл, предложенный сайтом Boosty по HTTPS.";
    private static final String ACCESS = "Ссылка содержит параметры доступа или неподдерживаемые параметры. "
            + "Откройте запись в плеере Boosty.";
    private static final String FORMAT = "Поддерживаются отдельные файлы MP4, M4V, MKV и WebM. "
            + "Потоковое видео и плейлисты доступны в плеере Boosty.";
    private static final String NAME = "Сайт передал неподдерживаемое имя файла.";
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}\\u2028\\u2029\\ufffd]");
    private static final Pattern HOST = Pattern.compile("(?:[a-z0-9-]+\\.)*(?:boosty\\.to|boostycdn\\.com)");
    private static final Pattern OPTION = Pattern.compile(
            "(?i)(?:(?:download|attachment)(?:=1|=true)?|locale=[a-z]{2}(?:_[a-z]{2})?)");
    private static final Pattern SAFE_NAME = Pattern.compile("[\\p{L}\\p{M}\\p{N} _.,+'()!\\[\\]-]{1,200}");
    private static final Pattern EXCLUDED = Pattern.compile(
            "(?i)(?:^|[/.])(?:m3u8?|mpd|m4s|m2ts|ts|ism|ismc|isml|f4m|pls|hls|dash|manifest|"
                    + "playlist|segments|auth|oauth|login|logout|session|token)(?:$|[/.])");

    final String name, mime, extension, reason;

    private DownloadPolicy(String name, String mime, String extension, String reason) {
        this.name = name;
        this.mime = mime;
        this.extension = extension;
        this.reason = reason;
    }

    boolean allowed() { return reason.isEmpty(); }

    private static DownloadPolicy reject(String reason) {
        return new DownloadPolicy("", "", "", reason);
    }

    static DownloadPolicy check(String url, String disposition, String mime) {
        if (url == null || url.length() > 4096 || CONTROL.matcher(url).find()) return reject(SOURCE);
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ignored) {
            return reject(SOURCE);
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || !host.equalsIgnoreCase(uri.getRawAuthority())
                || !HOST.matcher(host.toLowerCase(Locale.ROOT)).matches()) return reject(SOURCE);
        if (uri.getRawFragment() != null) return reject(ACCESS);
        if (uri.getRawQuery() != null) {
            for (String param : uri.getRawQuery().split("&", -1)) {
                if (!OPTION.matcher(param).matches()) return reject(ACCESS);
            }
        }
        String path = uri.getPath();
        if (path == null || path.length() < 2 || !path.startsWith("/")
                || uri.getRawPath().toLowerCase(Locale.ROOT).contains("%2f")
                || CONTROL.matcher(path).find() || EXCLUDED.matcher(path).find()) return reject(FORMAT);
        String[] parts = path.substring(1).split("/", -1);
        for (String part : parts) if (!safeName(part)) return reject(SOURCE);
        String file = parts[parts.length - 1];
        String fromPath = extension(file);
        if (file.contains(".") && fromPath.isEmpty()) return reject(FORMAT);

        String proposed = null;
        if (disposition != null && !disposition.isEmpty()) {
            if (disposition.length() > 2048 || CONTROL.matcher(disposition).find()) return reject(NAME);
            String[] fields = disposition.split(";", -1);
            if (!"attachment".equalsIgnoreCase(fields[0].trim())) return reject(FORMAT);
            String plain = null, encoded = null;
            for (int i = 1; i < fields.length; i++) {
                String field = fields[i].trim();
                if (field.isEmpty()) continue;
                int eq = field.indexOf('=');
                if (eq < 1) return reject(NAME);
                String key = field.substring(0, eq).trim();
                String value = field.substring(eq + 1).trim();
                if ("filename".equalsIgnoreCase(key)) {
                    if (plain != null) return reject(NAME);
                    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                        value = value.substring(1, value.length() - 1);
                    }
                    plain = value;
                } else if ("filename*".equalsIgnoreCase(key)) {
                    if (encoded != null || !value.regionMatches(true, 0, "UTF-8''", 0, 7)) return reject(NAME);
                    try {
                        encoded = URLDecoder.decode(value.substring(7).replace("+", "%2B"), "UTF-8");
                    } catch (IllegalArgumentException | UnsupportedEncodingException ignored) {
                        return reject(NAME);
                    }
                } else {
                    return reject(NAME);
                }
            }
            if ((plain != null && !safeName(plain)) || (encoded != null && !safeName(encoded))) return reject(NAME);
            if (plain != null && encoded != null && !extension(plain).equals(extension(encoded))) return reject(FORMAT);
            proposed = encoded != null ? encoded : plain;
        }
        String name = proposed == null ? file : proposed;
        String ext = extension(name);
        if (ext.isEmpty() || (!fromPath.isEmpty() && !ext.equals(fromPath))) return reject(FORMAT);
        if (mime != null && (mime.length() > 256 || CONTROL.matcher(mime).find())) return reject(FORMAT);
        String type = mime == null ? "" : mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        String canonical = switch (ext) {
            case "mp4" -> "video/mp4";
            case "m4v" -> "video/x-m4v";
            case "mkv" -> "video/x-matroska";
            default -> "video/webm";
        };
        boolean matches = switch (type) {
            case "", "application/octet-stream", "binary/octet-stream" -> true;
            case "video/mp4", "video/m4v", "video/x-m4v" -> ext.equals("mp4") || ext.equals("m4v");
            case "video/matroska", "video/x-matroska" -> ext.equals("mkv");
            case "video/webm" -> ext.equals("webm");
            default -> false;
        };
        if (!matches) return reject(FORMAT);
        if (name.length() > 96) {
            int cut = Character.isHighSurrogate(name.charAt(89)) ? 89 : 90;
            name = name.substring(0, cut).replaceFirst("[ .]+$", "") + "…." + ext;
        }
        return new DownloadPolicy(name, canonical, ext, "");
    }

    private static boolean safeName(String value) {
        return SAFE_NAME.matcher(value).matches() && !value.startsWith(".")
                && !value.endsWith(".") && !value.contains("..")
                && value.equals(value.trim()) && !EXCLUDED.matcher(value).find();
    }

    static String displayName(String name) {
        return name != null && name.length() <= 96 && safeName(name.replace("…", ""))
                && !extension(name).isEmpty() ? name : "Локальный файл";
    }

    static String extension(String value) {
        if (value == null) return "";
        int dot = value.lastIndexOf('.');
        if (dot <= 0) return "";
        String ext = value.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (ext) {
            case "mp4", "m4v", "mkv", "webm" -> ext;
            default -> "";
        };
    }

    // A redirect to a sign-in page can still yield HTTP 200. Check only the local file header.
    static boolean hasVideoHeader(String name, byte[] prefix) {
        if (prefix == null || prefix.length < 12) return false;
        return switch (extension(name)) {
            case "mp4", "m4v" -> prefix[4] == 'f' && prefix[5] == 't' && prefix[6] == 'y' && prefix[7] == 'p';
            case "mkv", "webm" -> prefix[0] == 0x1a && prefix[1] == 0x45
                    && prefix[2] == (byte) 0xdf && prefix[3] == (byte) 0xa3;
            default -> false;
        };
    }
}
