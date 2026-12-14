package tv.oprawa.boosty2;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Device-local navigation metadata. No thumbnails, media addresses or session state. */
final class Library {
    private static final String HISTORY = "history", FAVORITES = "favorites";
    private static final int LIMIT = 60;
    private static final Pattern PATH = Pattern.compile(
            "/[a-zA-Z0-9._-]{1,160}(?:/posts/[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12})?");
    private static final Pattern RESERVED = Pattern.compile(
            "(?i)\\.+|app|api|auth|oauth|login|logout|register|settings|.*\\.(?:m3u8?|mpd|m4[asv]|mp[34]|mov|webm|mkv|ts|aac|ogg|ogv|avi|flv)");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Cc}\\u00a0\\u202a-\\u202e\\u2066-\\u2069]+");
    private static final Pattern LINKS = Pattern.compile("(?i)(?:[a-z][a-z0-9+.-]*://|//|data:|blob:)\\S+");

    static final class Entry {
        final String path, title, author;
        final int position, duration;

        Entry(String path, String title, String author, int position, int duration) {
            this.path = cleanPath(path);
            this.title = label(title);
            this.author = label(author);
            this.duration = this.path.indexOf('/', 1) < 0 ? 0 : Math.max(0, duration);
            this.position = this.path.indexOf('/', 1) < 0 ? 0
                    : Math.max(0, this.duration > 0 ? Math.min(position, this.duration) : position);
        }

        private Entry withDefaults(Entry previous) {
            if (previous == null) return this;
            boolean noSample = position == 0 && duration == 0;
            return new Entry(path, title.isEmpty() ? previous.title : title,
                    author.isEmpty() ? previous.author : author,
                    noSample ? previous.position : position,
                    duration == 0 ? previous.duration : duration);
        }

        private boolean same(Entry other) {
            return other != null && path.equals(other.path) && title.equals(other.title)
                    && author.equals(other.author) && position == other.position && duration == other.duration;
        }
    }

    private static String cleanPath(String raw) {
        if (raw == null || !raw.startsWith("/")) return "";
        int end = raw.length(), query = raw.indexOf('?'), fragment = raw.indexOf('#');
        if (query >= 0) end = query;
        if (fragment >= 0) end = Math.min(end, fragment);
        if (end > 0 && raw.charAt(end - 1) == '/') end--;
        if (end < 2 || end > 205) return "";
        String path = raw.substring(0, end);
        if (!PATH.matcher(path).matches()) return "";
        int slash = path.indexOf('/', 1);
        String slug = path.substring(1, slash < 0 ? path.length() : slash);
        return RESERVED.matcher(slug).matches() ? "" : path;
    }

    private static String label(String value) {
        if (value == null || value.isEmpty()) return "";
        String text = value.substring(0, Math.min(value.length(), 512));
        text = SPACES.matcher(LINKS.matcher(text).replaceAll(" ")).replaceAll(" ").trim();
        int end = Math.min(160, text.length());
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

    private final SharedPreferences storage;
    private final ArrayList<Entry> history, favorites;

    Library(Context context) {
        storage = context.getSharedPreferences("boosty_library_v1", Context.MODE_PRIVATE);
        history = read(HISTORY);
        favorites = read(FAVORITES);
    }

    private ArrayList<Entry> read(String key) {
        ArrayList<Entry> result = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(storage.getString(key, "[]"));
            for (int i = 0; i < Math.min(rows.length(), LIMIT); i++) {
                JSONArray row = rows.optJSONArray(i);
                if (row == null || row.length() != 5) continue;
                Entry item = new Entry(row.optString(0), row.optString(1), row.optString(2),
                        row.optInt(3), row.optInt(4));
                if (!item.path.isEmpty() && index(result, item.path) < 0) result.add(item);
            }
        } catch (JSONException | ClassCastException ignored) {
            // A malformed list must not block launch or affect the other list.
        }
        return result;
    }

    private static String encode(List<Entry> entries) {
        JSONArray rows = new JSONArray();
        for (Entry e : entries) {
            rows.put(new JSONArray().put(e.path).put(e.title).put(e.author).put(e.position).put(e.duration));
        }
        return rows.toString();
    }

    private static int index(List<Entry> entries, String path) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).path.equals(path)) return i;
        return -1;
    }

    private static void prepend(List<Entry> entries, Entry item) {
        entries.add(0, item);
        if (entries.size() > LIMIT) entries.remove(LIMIT);
    }

    synchronized Entry get(String path) {
        String key = cleanPath(path);
        int i = index(history, key);
        if (i >= 0) return history.get(i);
        i = index(favorites, key);
        return i < 0 ? null : favorites.get(i);
    }

    synchronized boolean favorite(String path) {
        return index(favorites, cleanPath(path)) >= 0;
    }

    synchronized boolean toggle(Entry item) {
        if (item == null || item.path.isEmpty()) return false;
        int i = index(favorites, item.path);
        if (i >= 0) favorites.remove(i);
        else prepend(favorites, item.withDefaults(get(item.path)));
        storage.edit().putString(FAVORITES, encode(favorites)).apply();
        return i < 0;
    }

    synchronized void remember(Entry item) {
        if (item == null || item.path.isEmpty()) return;
        int i = index(history, item.path), f = index(favorites, item.path);
        Entry saved = item.withDefaults(i >= 0 ? history.get(i) : f >= 0 ? favorites.get(f) : null);
        boolean updateFavorite = f >= 0 && !saved.same(favorites.get(f));
        if (i == 0 && !updateFavorite && saved.same(history.get(0))) return;
        if (i >= 0) history.remove(i);
        prepend(history, saved);
        SharedPreferences.Editor edit = storage.edit().putString(HISTORY, encode(history));
        if (updateFavorite) {
            favorites.set(f, saved);
            edit.putString(FAVORITES, encode(favorites));
        }
        edit.apply();
    }

    synchronized void clearHistory() {
        history.clear();
        for (int i = 0; i < favorites.size(); i++) {
            Entry old = favorites.get(i);
            favorites.set(i, new Entry(old.path, old.title, old.author, 0, 0));
        }
        storage.edit().remove(HISTORY).putString(FAVORITES, encode(favorites)).apply();
    }

    synchronized List<Entry> list(boolean favorites) {
        return new ArrayList<>(favorites ? this.favorites : history);
    }
}
