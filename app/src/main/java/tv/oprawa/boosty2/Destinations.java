package tv.oprawa.boosty2;

import java.net.URI;
import java.util.regex.Pattern;

final class Destinations {
    static final String SITE = "https://boosty.to/";
    private static final String RU = "?locale=ru_RU";
    static final String HOME = SITE + RU;
    static final String FEED = SITE + "app/feed" + RU;
    static final String FOLLOWING = SITE + "app/settings/subscriptions" + RU;
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9._-]+");

    static String fromInput(String input) {
        String s = input.trim();
        if (s.startsWith("@")) s = s.substring(1);
        if (s.startsWith("boosty.to/")) s = "https://" + s;
        if (NAME.matcher(s).matches() && !s.equals(".") && !s.equals("..")) return SITE + s + RU;
        try {
            URI uri = URI.create(s);
            if ("https".equalsIgnoreCase(uri.getScheme()) && "boosty.to".equalsIgnoreCase(uri.getHost())
                    && uri.getPort() == -1 && uri.getRawUserInfo() == null) {
                if (uri.getRawQuery() == null && uri.getRawFragment() == null) return uri.toASCIIString() + RU;
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Keep the dialog open for correction.
        }
        return null;
    }

    private Destinations() {}
}
