package tv.oprawa.boosty2;

import java.util.ArrayDeque;

/** Recent counter deltas for the on-screen readout. No background work or persistence. */
final class SlidingStats {
    private static final long WINDOW_MS = 10_000;
    private final ArrayDeque<Point> points = new ArrayDeque<>();

    private static final class Point {
        final long ms;
        final int width, height, buffer, dropped, total, waits, waitTime;
        final boolean waiting;

        Point(long ms, int[] n) {
            this.ms = ms;
            width = n[0];
            height = n[1];
            buffer = n[2];   // tenths of a second
            dropped = n[3];
            total = n[4];
            waits = n[5];
            waitTime = n[6]; // tenths of a second
            waiting = n[7] == 1;
        }

        static Point read(String raw, long ms) {
            if (ms < 0 || raw == null || raw.length() > 128 ||
                    !raw.startsWith("[") || !raw.endsWith("]")) return null;
            String[] parts = raw.substring(1, raw.length() - 1).split(",", -1);
            if (parts.length != 8) return null;
            int[] n = new int[8];
            try {
                for (int i = 0; i < n.length; i++) n[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (n[0] <= 0 || n[0] > 32768 || n[1] <= 0 || n[1] > 32768 ||
                    n[2] < 0 || n[3] < -1 || n[4] < -1 || n[3] > n[4] ||
                    n[5] < 0 || n[6] < 0 || n[7] < 0 || n[7] > 1) return null;
            return new Point(ms,n);
        }

        boolean follows(Point p) {
            return ms > p.ms && ms - p.ms <= WINDOW_MS &&
                    width == p.width && height == p.height &&
                    waits >= p.waits && waitTime >= p.waitTime &&
                    (total < 0) == (p.total < 0) && (dropped < 0) == (p.dropped < 0) &&
                    total >= p.total && dropped >= p.dropped && dropped - p.dropped <= total - p.total;
        }
    }

    void reset() {
        points.clear();
    }

    // elapsedMs is a monotonic timestamp, e.g. SystemClock.elapsedRealtime().
    // Count total frames per elapsed second, not a claimed source or display rate.
    String update(String raw, long elapsedMs) {
        Point now = Point.read(raw,elapsedMs);
        Point prev = points.peekLast();
        if (now == null || prev == null || !now.follows(prev)) {
            reset();
            if (now != null) points.addLast(now);
            return "";
        }
        boolean stalled = now.waits > prev.waits || now.waitTime > prev.waitTime;
        String hint = stalled && now.buffer <= 20 ? "Мало запаса · Проверьте сеть" : "";
        points.addLast(now);
        while (now.ms - points.getFirst().ms > WINDOW_MS) points.removeFirst();
        if (now.total < 0) return hint;

        // Paused, stalled and ended videos can all have a stationary frame count.
        // Never diagnose that as poor decoding or a zero-fps source.
        if (now.total == prev.total) {
            if (!now.waiting && !stalled) {
                reset();
                points.addLast(now);
            }
            return withHint("Нет новых кадров",hint);
        }

        Point first = points.getFirst();
        long ms = now.ms - first.ms;
        if (ms < 1000) return hint;
        long frames = now.total - first.total;
        String loss = "—";
        if (now.dropped >= 0) {
            long drops = now.dropped - first.dropped;
            long tenths = Math.round(drops * 1000.0 / frames);
            loss = (tenths == 0 && drops > 0 ? "<0,1" : decimal(tenths)) + "%";
            if (ms >= 3000 && frames >= 30 && drops * 100 >= frames * 5 &&
                    now.buffer > 100 && now.height > 480 && !now.waiting) {
                hint = "↑  Попробуйте 480p";
            }
        }
        String seconds = decimal(Math.round(ms / 100.0));
        String rate = decimal(Math.round(frames * 10_000.0 / ms));
        return withHint("За " + seconds + " с   ·   Пропуски " + loss + "   ·   ≈" + rate + " кадр/с",hint);
    }

    private static String withHint(String line, String hint) {
        return hint.isEmpty() ? line : line + "\n" + hint;
    }

    private static String decimal(long tenths) {
        return tenths % 10 == 0 ? Long.toString(tenths / 10) : tenths / 10 + "," + tenths % 10;
    }
}
