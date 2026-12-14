package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/** A transient remote-control readout. No animation loop, WebView access or player ownership. */
@SuppressLint("ViewConstructor")
final class PlayerHud extends View {
    static final class Sample {
        final int position, duration, buffered;
        final boolean paused, seeking;

        private Sample(int[] n) {
            position = n[0];
            duration = n[1];
            paused = n[2] == 1;
            buffered = duration > 0 ? Math.min(duration, n[3]) : n[3];
            seeking = n[4] == 1;
        }

        static Sample parse(String raw) {
            if (raw == null || raw.length() > 80 || !raw.startsWith("[") || !raw.endsWith("]")) return null;
            String[] parts = raw.substring(1, raw.length() - 1).split(",", -1);
            if (parts.length != 5) return null;
            int[] n = new int[5];
            try {
                for (int i = 0; i < n.length; i++) {
                    String field = parts[i].trim();
                    for (int j = 0; j < field.length(); j++) {
                        if (field.charAt(j) < '0' || field.charAt(j) > '9') return null;
                    }
                    n[i] = Integer.parseInt(field);
                }
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (n[2] > 1 || n[4] > 1 || n[3] < n[0] || (n[1] > 0 && n[0] > n[1])) return null;
            return new Sample(n);
        }
    }

    static int position(String raw) {
        Sample s = Sample.parse(raw);
        return s == null ? -1 : s.position;
    }

    static int duration(String raw) {
        Sample s = Sample.parse(raw);
        return s == null ? -1 : s.duration;
    }

    static String clock(int seconds) {
        int hours = seconds / 3600, minutes = seconds / 60 % 60, rest = seconds % 60;
        return (hours > 0 ? hours + ":" + (minutes < 10 ? "0" : "") : "") +
                minutes + (rest < 10 ? ":0" : ":") + rest;
    }

    private static final int LIGHT = 0xfff8f9fa, MUTED = 0xffc6cad1, ACCENT = 0xffff712f;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint();
    private final Path triangle = new Path();
    private final Runnable dismiss = this::hide;
    private Sample sample;
    private String title, time, total;

    PlayerHud(Context context) {
        super(context);
        setVisibility(GONE);
        setFocusable(false);
        setClickable(false);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        shade.setShader(new LinearGradient(0, 330, 0, 540, 0x00000000, 0xd9000000, Shader.TileMode.CLAMP));
        triangle.moveTo(87, 421);
        triangle.lineTo(87, 439);
        triangle.lineTo(101, 430);
        triangle.close();
    }

    boolean show(String command, String raw) {
        Sample s = Sample.parse(raw);
        if (s == null) {
            hide();
            return false;
        }
        sample = s;
        if ("forward".equals(command)) title = "Вперёд на 10 с";
        else if ("back".equals(command)) title = "Назад на 10 с";
        else if ("resume".equals(command)) title = "С места остановки";
        else if (s.duration > 0 && s.position == s.duration && s.paused) title = "Конец видео";
        else title = s.paused ? "Пауза" : "Воспроизведение";
        time = clock(s.position);
        total = s.duration > 0 ? clock(s.duration) : "Перемотка недоступна";
        setContentDescription(title + "  " + time + "  " + total);
        setVisibility(VISIBLE);
        invalidate();
        removeCallbacks(dismiss);
        postDelayed(dismiss, 2700);
        return true;
    }

    void hide() {
        removeCallbacks(dismiss);
        setVisibility(GONE);
        sample = null;
        setContentDescription(null);
    }

    @Override protected void onDetachedFromWindow() {
        hide();
        super.onDetachedFromWindow();
    }

    private void box(Canvas c, float left, float top, float right, float bottom, float r, int color) {
        fill.setColor(color);
        c.drawRoundRect(left, top, right, bottom, r, r, fill);
    }

    private void label(Canvas c, String value, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(value, x, y, text);
    }

    private void key(Canvas c, float x, float width, String key, String action) {
        box(c, x, 418, x + width, 442, 7, 0xff383b41);
        label(c, key, x + width / 2, 435, 14, LIGHT, Paint.Align.CENTER);
        label(c, action, x + width + 9, 435, 14, MUTED, Paint.Align.LEFT);
    }

    @Override protected void onDraw(Canvas c) {
        Sample s = sample;
        if (s == null) return;
        float scale = Math.min(getWidth() / 960f, getHeight() / 540f);
        c.save();
        c.translate((getWidth() - 960 * scale) / 2, getHeight() - 540 * scale);
        c.scale(scale, scale);
        c.drawRect(0, 330, 960, 540, shade);
        box(c, 48, 392, 912, 506, 21, 0xff15171b);
        fill.setColor(ACCENT);
        c.drawCircle(92, 430, 19, fill);
        if (s.paused) {
            box(c, 85, 422, 90, 438, 1.5f, LIGHT);
            box(c, 94, 422, 99, 438, 1.5f, LIGHT);
        } else {
            fill.setColor(LIGHT);
            c.drawPath(triangle, fill);
        }
        label(c, title, 125, 437, 21, LIGHT, Paint.Align.LEFT);
        key(c, s.duration > 0 ? 530 : 645, 35, "ОК", s.paused ? "Смотреть" : "Пауза");
        if (s.duration > 0) key(c, 669, 46, "← →", "10 с");
        key(c, 785, 27, "↓", Boolean.TRUE.equals(getTag()) ? "Панель" : "Курсор");
        label(c, time, 73, 479, 15, LIGHT, Paint.Align.LEFT);
        label(c, total, 887, 479, 15, MUTED, Paint.Align.RIGHT);
        if (s.duration > 0) {
            float left = 73 + Math.max(61, text.measureText(time)) + 15;
            float right = 887 - Math.max(61, text.measureText(total)) - 15;
            float width = right - left;
            float now = left + width * s.position / s.duration;
            box(c, left, 471, right, 476, 2.5f, 0xff383b41);
            box(c, left, 471, left + width * s.buffered / s.duration, 476, 2.5f, 0xff80848d);
            box(c, left, 471, now, 476, 2.5f, ACCENT);
            fill.setColor(ACCENT);
            c.drawCircle(now, 473.5f, 6, fill);
        }
        c.restore();
    }
}
