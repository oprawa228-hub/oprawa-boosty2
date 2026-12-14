package tv.oprawa.boosty2;

final class PlaybackSample {
    private static String seconds(int tenths) {
        return (tenths / 10) + "," + (tenths % 10) + " с";
    }

    static String label(String raw) {
        if (raw == null || raw.length() > 128 || !raw.startsWith("[") || !raw.endsWith("]")) return "";
        String[] parts = raw.substring(1, raw.length() - 1).split(",", -1);
        if (parts.length != 8) return "";
        int[] m = new int[8];
        try {
            for (int i = 0; i < m.length; i++) m[i] = Integer.parseInt(parts[i].trim());
        } catch (NumberFormatException ignored) {
            return "";
        }
        if (m[0] <= 0 || m[1] <= 0 || m[0] > 32768 || m[1] > 32768 || m[2] < 0 ||
                m[3] < -1 || m[4] < -1 || m[3] > m[4] || m[5] < 0 || m[6] < 0 ||
                (m[7] != 0 && m[7] != 1)) return "";
        String frames = m[3] < 0 || m[4] <= 0 ? "—" : m[3] + "/" + m[4];
        return m[0] + "×" + m[1] + "     Запас " + seconds(m[2]) +
                (m[7] == 1 ? "    •    Загрузка" : "") +
                "\nОжидания  " + m[5] + "   ·   " + seconds(m[6]) +
                "\nПропуски кадров  " + frames;
    }
}
