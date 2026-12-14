package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

/** Passive TV overlay. The player supplies absolute positions in milliseconds and owns all input. */
@SuppressLint("ViewConstructor")
final class NativeHud extends FrameLayout {
    private static final int LIGHT = 0xfffafbfc, SOFT = 0xffdadee3, ORANGE = 0xffff702e;
    private static final int INK = 0xff17191d;
    private static final float LEFT = 40, RIGHT = 920, TRACK = 424;
    private static final String[] KEYS = {"ОК", "← →", "↑", "↓", "Удержать ОК", "Назад"};
    private final String[] hints = {"Пауза", "10 с", "Качество", "Параметры", "Статистика", "Выход"};
    private final float[] keys = new float[KEYS.length], groups = new float[KEYS.length];
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final TextPaint type = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint();
    private final Path logoMask = new Path(), play = new Path();
    private final Drawable logo;
    private final ProgressBar loading;
    private final Runnable reveal = this::revealLoading, conceal = this::hideLoading;
    private boolean visible = true, playing, buffering, seekable, seeking;
    private long shownAt;
    private float currentX, bufferedX, pendingX, statsWidth, hintWidth;
    private String name = "", caption = "", quality = "", position = "0:00", duration = "";
    private String pending = "", offset = "", details = "";
    private String[] rows = new String[0];

    NativeHud(Context context) {
        super(context);
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        type.setTypeface(medium);
        logo = context.getDrawable(R.drawable.boosty_square);
        if (logo != null) logo.setBounds(40, 27, 73, 60);
        logoMask.addRoundRect(40, 27, 73, 60, 8, 8, Path.Direction.CW);
        play.moveTo(-6, -10);
        play.lineTo(10, 0);
        play.lineTo(-6, 10);
        play.close();
        shade.setShader(new LinearGradient(0, 0, 0, 540, new int[]{
                0xb8000000, 0x00000000, 0x00000000, 0x91030509, 0xdf05070b, 0xf207090c
        }, new float[]{0, .24f, .43f, .64f, .8f, 1}, Shader.TileMode.CLAMP));
        loading = new ProgressBar(context);
        loading.setIndeterminate(true);
        loading.setIndeterminateTintList(ColorStateList.valueOf(ORANGE));
        GradientDrawable disk = new GradientDrawable();
        disk.setShape(GradientDrawable.OVAL);
        disk.setColor(0xe5111317);
        loading.setBackground(disk);
        loading.setContentDescription("Загрузка");
        loading.setVisibility(GONE);
        addView(loading, new LayoutParams(1, 1, Gravity.CENTER));
        refreshKeys();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float s = Math.min(w / 960f, h / 540f);
        int side = Math.max(1, Math.round(58 * s)), pad = Math.round(13 * s);
        loading.setPadding(pad, pad, pad, pad);
        loading.setLayoutParams(new LayoutParams(side, side, Gravity.CENTER));
    }

    void title(String text) {
        name = oneLine(text);
        fitTitle();
        if (visible) invalidate();
    }

    void controls(boolean show) {
        if (show == visible) return;
        visible = show;
        invalidate();
    }

    void update(long positionMs, long durationMs, long bufferedMs, boolean playing,
                boolean buffering, String quality, long pendingSeekMs) {
        boolean canSeek = durationMs > 0;
        boolean preview = canSeek && pendingSeekMs >= 0;
        boolean newHints = this.playing != playing || seekable != canSeek || seeking != preview;
        this.playing = playing;
        seekable = canSeek;
        seeking = preview;
        if (newHints) refreshKeys();
        if (this.buffering != buffering) {
            this.buffering = buffering;
            removeCallbacks(reveal);
            removeCallbacks(conceal);
            if (buffering) {
                if (loading.getVisibility() != VISIBLE) postDelayed(reveal, 350);
            } else if (loading.getVisibility() == VISIBLE) {
                postDelayed(conceal, Math.max(0, 400 - (SystemClock.uptimeMillis() - shownAt)));
            }
        }
        long pos = Math.max(0, canSeek ? Math.min(positionMs, durationMs) : positionMs);
        long seek = preview ? Math.min(pendingSeekMs, durationMs) : pos;
        currentX = x(pos, durationMs);
        bufferedX = x(Math.max(bufferedMs, pos), durationMs);
        pendingX = x(seek, durationMs);
        String oldPosition = position, oldDuration = duration;
        position = clock(pos);
        duration = canSeek ? "  /  " + clock(durationMs) : "";
        if (!position.equals(oldPosition) || !duration.equals(oldDuration)) fitTitle();
        if (preview) {
            pending = clock(seek);
            offset = (seek < pos ? "−" : "+") + clock(Math.abs(seek - pos));
        }
        this.quality = clipped(oneLine(quality), 14, 215);
        if (visible) invalidate();
    }

    void stats(String text) {
        String value = text == null ? "" : text.trim();
        if (value.equals(details)) return;
        details = value;
        rows = value.isEmpty() ? new String[0] : value.split("\\r?\\n", 8);
        statsWidth = 144;
        for (int i = 0; i < rows.length; i++) {
            rows[i] = clipped(oneLine(rows[i]), 14, 366);
            statsWidth = Math.max(statsWidth, type.measureText(rows[i]) + 30);
        }
        invalidate();
    }

    private void revealLoading() {
        if (!buffering || !isAttachedToWindow()) return;
        shownAt = SystemClock.uptimeMillis();
        loading.setVisibility(VISIBLE);
    }

    private void hideLoading() {
        if (!buffering) loading.setVisibility(GONE);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(reveal);
        removeCallbacks(conceal);
        loading.setVisibility(GONE);
        buffering = false;
        super.onDetachedFromWindow();
    }

    private static float x(long time, long duration) {
        if (duration <= 0) return LEFT;
        return LEFT + (RIGHT - LEFT) * Math.min(1f, (float) time / duration);
    }

    private static String clock(long ms) {
        long seconds = ms / 1000, hours = seconds / 3600, m = seconds / 60 % 60, s = seconds % 60;
        return (hours > 0 ? hours + ":" + (m < 10 ? "0" : "") : "") +
                m + (s < 10 ? ":0" : ":") + s;
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace('\n',' ').replace('\r',' ').trim();
    }

    private String clipped(String value, int size, float width) {
        type.setTextSize(size);
        return TextUtils.ellipsize(value, type, Math.max(1, width), TextUtils.TruncateAt.END).toString();
    }

    private void fitTitle() {
        type.setTextSize(18);
        float times = type.measureText(position) + type.measureText(duration);
        caption = clipped(name.isEmpty() ? "Boosty" : name, 25, RIGHT - 100 - times - 32);
    }

    private void refreshKeys() {
        hints[0] = playing ? "Пауза" : "Смотреть";
        hints[5] = seeking ? "Отмена" : "Выход";
        hintWidth = 0;
        for (int i = 0; i < KEYS.length; i++) {
            if (i == 1 && !seekable) { groups[i] = 0; continue; }
            type.setTextSize(13);
            keys[i] = Math.max(26, type.measureText(KEYS[i]) + 15);
            type.setTextSize(14);
            groups[i] = keys[i] + 8 + type.measureText(hints[i]);
            hintWidth += groups[i];
        }
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        fill.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, fill);
    }

    private void label(Canvas c, String text, float x, float base, float size, int color, Paint.Align align) {
        type.setTextSize(size);
        type.setColor(color);
        type.setTextAlign(align);
        c.drawText(text, x, base, type);
    }

    @Override protected void onDraw(Canvas c) {
        if (!visible && rows.length == 0) return;
        float scale = Math.min(getWidth() / 960f, getHeight() / 540f);
        c.save();
        c.translate((getWidth() - 960 * scale) / 2, (getHeight() - 540 * scale) / 2);
        c.scale(scale, scale);
        if (visible) {
            c.drawRect(0, 0, 960, 540, shade);
            drawBrand(c);
            drawTransport(c);
            drawKeys(c);
        }
        if (rows.length > 0) drawStats(c);
        c.restore();
    }

    private void drawBrand(Canvas c) {
        if (logo != null) {
            c.save();
            c.clipPath(logoMask);
            logo.draw(c);
            c.restore();
        }
        label(c, "Boosty", 84, 51, 21, LIGHT, Paint.Align.LEFT);
        if (quality.isEmpty()) return;
        type.setTextSize(14);
        float left = RIGHT - type.measureText(quality) - 39;
        box(c, left, 29, RIGHT, 58, 9, 0xdf16191e);
        fill.setColor(ORANGE);
        c.drawCircle(left + 14, 43.5f, 3.5f, fill);
        label(c, quality, RIGHT - 13, 49, 14, LIGHT, Paint.Align.RIGHT);
    }

    private void drawTransport(Canvas c) {
        float y = seeking ? 337 : 375;
        c.save();
        c.translate(62, y);
        fill.setColor(ORANGE);
        c.drawCircle(0, 0, 22, fill);
        if (playing) {
            box(c, -8, -9, -2, 9, 1.5f, LIGHT);
            box(c, 2, -9, 8, 9, 1.5f, LIGHT);
        } else {
            fill.setColor(LIGHT);
            c.drawPath(play, fill);
        }
        c.restore();
        label(c, caption, 100, y + 8, 25, LIGHT, Paint.Align.LEFT);
        label(c, duration, RIGHT, y + 6, 18, SOFT, Paint.Align.RIGHT);
        label(c, position, RIGHT - type.measureText(duration), y + 6, 18, LIGHT, Paint.Align.RIGHT);
        if (!seekable) return;
        box(c, LEFT, TRACK-3, RIGHT, TRACK+3, 3, 0x50ffffff);
        box(c, LEFT, TRACK-3, bufferedX, TRACK+3, 3, 0x88ffffff);
        box(c, LEFT, TRACK-3, currentX, TRACK+3, 3, ORANGE);
        if (seeking) {
            box(c, Math.min(currentX,pendingX), TRACK-3, Math.max(currentX,pendingX), TRACK+3, 3, LIGHT);
            type.setTextSize(21);
            float mainWidth = type.measureText(pending);
            type.setTextSize(15);
            float width = mainWidth + type.measureText(offset) + 44;
            float start = Math.max(LEFT, Math.min(RIGHT - width, pendingX - width / 2));
            box(c, start, 371, start + width, 410, 11, LIGHT);
            label(c, pending, start + 16, 398, 21, INK, Paint.Align.LEFT);
            label(c, offset, start + width - 16, 397, 15, 0xffb03a00, Paint.Align.RIGHT);
        }
        fill.setColor(LIGHT);
        c.drawCircle(pendingX, TRACK, seeking ? 8 : 6, fill);
        fill.setColor(ORANGE);
        c.drawCircle(pendingX, TRACK, seeking ? 5 : 3.5f, fill);
    }

    private void drawKeys(Canvas c) {
        int spaces = KEYS.length - (seekable ? 1 : 2);
        float gap = Math.max(12, (RIGHT - LEFT - hintWidth) / spaces);
        c.save();
        c.translate(LEFT, 480);
        float fit = Math.min(1f, (RIGHT - LEFT) / (hintWidth + gap * spaces));
        c.scale(fit, fit);
        float x = 0;
        for (int i = 0; i < KEYS.length; i++) {
            if (groups[i] == 0) continue;
            box(c, x, -13, x+keys[i], 13, 7, 0xff33363c);
            label(c, KEYS[i], x+keys[i]/2, 4.5f, 13, LIGHT, Paint.Align.CENTER);
            label(c, hints[i], x+keys[i]+8, 5, 14, SOFT, Paint.Align.LEFT);
            x += groups[i] + gap;
        }
        c.restore();
    }

    private void drawStats(Canvas c) {
        float top = visible ? 76 : 28;
        box(c, LEFT, top, LEFT+statsWidth, top+45+rows.length*20, 13, 0xee111317);
        box(c, LEFT+15, top+13, LEFT+18, top+27, 1.5f, ORANGE);
        label(c, "Статистика", LEFT+26, top+25, 15, LIGHT, Paint.Align.LEFT);
        for (int i=0; i<rows.length; i++) {
            label(c, rows[i], LEFT+15, top+46+i*20, 14, SOFT, Paint.Align.LEFT);
        }
    }
}
