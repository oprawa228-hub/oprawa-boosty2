package tv.oprawa.boosty2;

/** Shared horizontal coordinates on the 960 x 540 design surface. */
final class RailMotion {
    static final float COMPACT = 67f, OPEN = 265f;
    static final int DURATION = 260;
    static float shift(float amount) {
        return (OPEN - COMPACT) * Math.max(0, Math.min(1, amount));
    }
    static float labels(float amount) {
        return Math.max(0, Math.min(1, (amount - .12f) / .70f));
    }
    static int dim(float amount) {
        return (Math.round(71 * amount) << 24) | 0x101113;
    }
    private RailMotion() {}
}
