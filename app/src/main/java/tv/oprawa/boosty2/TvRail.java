package tv.oprawa.boosty2;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.util.function.IntConsumer;

/** Only the painted edge intercepts touches. The catalog follows this same animation. */
final class TvRail extends View {
    static final int SEARCH = 0, HOME = 1, SUBS = 2, VIDEO = 3, FAV = 4,
            HISTORY = 5, SITE = 6, SETTINGS = 7;
    private static final String[] LABELS = {"Поиск", "Главная", "Подписки", "Видео",
            "Избранное", "История", "Сайт Boosty", "Настройки"};
    private static final float COMPACT = RailMotion.COMPACT, PAD = 13, HEIGHT = 41, STEP = 43;
    private static final int MUTED = 0xffb7bbc1, WHITE = 0xfff8f9fa, INK = 0xff0b0c0e;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Path[] glyphs = glyphs();
    private final Path play = new Path();
    private final ValueAnimator slide = ValueAnimator.ofFloat(0, 1);
    private final float density, fontSize;
    private float reveal, rowScale = 1, height;
    private int active = HOME, selected = HOME, touched = -1;
    private boolean expanded;
    private IntConsumer listener;
    interface Motion { void slide(float progress); }
    private Motion motion;
    void setMotion(Motion callback) { motion = callback; callback.slide(reveal); }
    private void update(float progress) {
        reveal = progress;
        if (motion != null) motion.slide(progress);
        invalidate();
    }

    TvRail(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        fontSize = Math.min(22, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16,
                getResources().getDisplayMetrics()) / density);
        brush.setStrokeJoin(Paint.Join.ROUND);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeWidth(1.85f);
        play.moveTo(10, 8.3f);
        play.lineTo(16.1f, 12);
        play.lineTo(10, 15.7f);
        play.close();
        slide.setInterpolator(new PathInterpolator(.30f, .05f, .22f, 1f));
        slide.addUpdateListener(value -> update((float) value.getAnimatedValue()));
        setClickable(true);
        setFocusable(false);
        setContentDescription(LABELS[HOME]);
    }

    void setListener(IntConsumer listener) {
        this.listener = listener;
    }

    int next(int from, int delta) {
        return Math.max(SEARCH, Math.min(SETTINGS, from + delta));
    }

    void show(int active, int selected, boolean expanded) {
        selected = next(selected, 0);
        if (this.active == active && this.selected == selected && this.expanded == expanded) return;
        this.active = active;
        this.selected = selected;
        setContentDescription(expanded ? LABELS[selected]
                : active >= SEARCH && active <= SETTINGS ? LABELS[active] : "Меню");
        if (this.expanded != expanded) {
            this.expanded = expanded;
            slide.cancel();
            float target = expanded ? 1 : 0;
            if (isShown() && isLaidOut() && ValueAnimator.areAnimatorsEnabled() && target != reveal) {
                slide.setFloatValues(reveal, target);
                slide.setDuration(Math.round(RailMotion.DURATION * Math.abs(target - reveal)));
                slide.start();
            } else {
                update(target);
            }
        }
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        slide.cancel();
        update(expanded ? 1 : 0);
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        height = h / density;
        rowScale = Math.min(1, height / (24 + STEP * SETTINGS + HEIGHT + 23));
    }

    private float top(int item) {
        if (item >= SITE) return height - (23 + HEIGHT + STEP * (SETTINGS - item)) * rowScale;
        return (24 + item * STEP) * rowScale;
    }

    private float width() {
        return COMPACT + RailMotion.shift(reveal);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.scale(density, density);
        float width = width();
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(reveal == 0 ? 0xff101113 : 0xff131517);
        canvas.drawRect(0, 0, width, height, brush);
        brush.setColor(0xff24262a);
        canvas.drawRect(width - 1f / density, 0, width, height, brush);
        canvas.clipRect(PAD, 0, width - PAD, height);
        brush.setTextSize(fontSize * rowScale);
        for (int item = SEARCH; item <= SETTINGS; item++) {
            boolean focus = expanded && item == selected;
            float y = top(item);
            float cy = y + HEIGHT * rowScale / 2;
            if (focus || (!expanded && item == active)) {
                brush.setColor(focus ? WHITE : 0xff252729);
                canvas.drawRoundRect(PAD, y, width - PAD, y + HEIGHT * rowScale, 11, 11, brush);
            }
            brush.setColor(focus ? INK : item == active ? WHITE : MUTED);
            brush.setStyle(Paint.Style.STROKE);
            canvas.save();
            canvas.translate(COMPACT / 2, cy);
            float scale = 23f / 24 * rowScale;
            canvas.scale(scale, scale);
            canvas.translate(-12, -12);
            canvas.drawPath(glyphs[item], brush);
            brush.setStyle(Paint.Style.FILL);
            if (item == VIDEO) canvas.drawPath(play, brush);
            canvas.restore();
            if (reveal > 0) {
                brush.setTypeface(focus || item == active ? medium : Typeface.DEFAULT);
                brush.setAlpha(Math.round(RailMotion.labels(reveal) * 255));
                canvas.drawText(LABELS[item], 65, cy - (brush.ascent() + brush.descent()) / 2, brush);
                if (focus && reveal > .93f) {
                    float x = width - PAD - 22;
                    canvas.drawLine(x - 2, cy - 4.5f, x + 2.5f, cy, brush);
                    canvas.drawLine(x + 2.5f, cy, x - 2, cy + 4.5f, brush);
                }
            }
        }
        canvas.restore();
    }

    private int itemAt(float x, float y) {
        if (x < 0 || x >= width()) return -1;
        for (int item = SEARCH; item <= SETTINGS; item++) {
            float offset = y - top(item);
            if (offset >= 0 && offset < HEIGHT * rowScale) return item;
        }
        return -1;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX() / density, y = event.getY() / density;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                if (x < 0 || x >= width()) return false;
                touched = itemAt(x, y);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (touched != itemAt(x, y)) touched = -1;
            }
            case MotionEvent.ACTION_UP -> {
                if (touched >= 0 && touched == itemAt(x, y)) performClick();
                touched = -1;
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> touched = -1;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (listener == null) return false;
        listener.accept(touched >= 0 ? touched : selected);
        return true;
    }

    // Paths share a 24 × 24 view box and are built once, outside the draw loop.
    private static Path[] glyphs() {
        Path[] icons = new Path[LABELS.length];
        for (int i = 0; i < icons.length; i++) icons[i] = new Path();
        Path p = icons[SEARCH];
        p.addCircle(10.3f, 10.3f, 7.1f, Path.Direction.CW);
        p.moveTo(15.4f, 15.4f);
        p.lineTo(21, 21);

        p = icons[HOME];
        p.moveTo(3.2f, 10.3f);
        p.quadTo(3.2f, 9.5f, 4, 8.9f);
        p.lineTo(11, 3.2f);
        p.quadTo(12, 2.4f, 13, 3.2f);
        p.lineTo(20, 8.9f);
        p.quadTo(20.8f, 9.5f, 20.8f, 10.3f);
        p.lineTo(20.8f, 19.2f);
        p.quadTo(20.8f, 21, 19, 21);
        p.lineTo(14.5f, 21);
        p.lineTo(14.5f, 14);
        p.lineTo(9.5f, 14);
        p.lineTo(9.5f, 21);
        p.lineTo(5, 21);
        p.quadTo(3.2f, 21, 3.2f, 19.2f);
        p.close();

        p = icons[SUBS];
        p.addCircle(8.7f, 7.6f, 3.7f, Path.Direction.CW);
        p.moveTo(2, 20);
        p.lineTo(2, 18.5f);
        p.cubicTo(2, 12.5f, 15.4f, 12.5f, 15.4f, 18.5f);
        p.lineTo(15.4f, 20);
        p.close();
        p.moveTo(15.5f, 4.1f);
        p.cubicTo(19.2f, 4.8f, 19.2f, 10.5f, 15.5f, 11.1f);
        p.moveTo(18, 14.7f);
        p.quadTo(22, 15.8f, 22, 18.8f);
        p.lineTo(22, 20);
        p.lineTo(19.5f, 20);

        icons[VIDEO].addRoundRect(2.2f, 4.6f, 21.8f, 19.4f, 3.5f, 3.5f, Path.Direction.CW);

        p = icons[FAV];
        p.moveTo(12, 20.8f);
        p.cubicTo(9, 18.2f, 2, 13.6f, 2, 9.1f);
        p.cubicTo(2, 3.8f, 8.6f, 1.7f, 12, 6.4f);
        p.cubicTo(15.4f, 1.7f, 22, 3.8f, 22, 9.1f);
        p.cubicTo(22, 13.6f, 15, 18.2f, 12, 20.8f);
        p.close();

        p = icons[HISTORY];
        p.addArc(3.5f, 3, 21.5f, 21, 198, 320);
        p.moveTo(2.6f, 4.9f);
        p.lineTo(3.7f, 9.5f);
        p.lineTo(8.3f, 8.5f);
        p.moveTo(12.5f, 7.1f);
        p.lineTo(12.5f, 12.2f);
        p.lineTo(15.8f, 14.4f);

        p = icons[SITE];
        p.addCircle(12, 12, 9.5f, Path.Direction.CW);
        p.addOval(7.9f, 2.5f, 16.1f, 21.5f, Path.Direction.CW);
        p.moveTo(2.5f, 12);
        p.lineTo(21.5f, 12);

        p = icons[SETTINGS];
        float[] radii = {8.1f, 9.9f, 9.9f, 8.1f};
        for (int i = 0; i < 32; i++) {
            double angle = (i - 1.5) * Math.PI / 16;
            float radius = radii[i % 4];
            float x = 12 + radius * (float) Math.cos(angle);
            float y = 12 + radius * (float) Math.sin(angle);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        p.addCircle(12, 12, 3.5f, Path.Direction.CW);
        return icons;
    }
}
