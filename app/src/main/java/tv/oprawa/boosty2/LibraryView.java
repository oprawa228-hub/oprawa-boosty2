package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Full-screen library below the 67dp navigation rail, with five complete rows per page. */
@SuppressLint("ViewConstructor")
final class LibraryView extends View {
    private static final int LIGHT = 0xfff8f9fa, INK = 0xff101113, ACCENT = 0xffff652e;
    private static final int MUTED = 0xffb7bbc1, DARK_MUTED = 0xff515760;
    private static final int[] AVATARS = {
            0xff804230, 0xff534a8e, 0xff216260, 0xff764465, 0xff375b84, 0xff70612f
    };
    private static final float LEFT = 27, RIGHT = 865, CENTER = (LEFT + RIGHT) / 2;
    private static final int PAGE = 5, TOP = 81, STRIDE = 80, HEIGHT = 72;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Path favoriteIcon = new Path(), historyIcon = new Path(), play = new Path();
    private final List<Row> rows = new ArrayList<>();
    private float scale, dx, dy;
    private int selected, first, touched = -1;
    private boolean favorites;
    private String count = "";
    private IntConsumer listener;

    private final class Row {
        final Library.Entry entry;
        final boolean post;
        final int color;
        final String initials, title, detail, time;
        final float progress;

        Row(Library.Entry e) {
            entry = e;
            int slash = e.path.indexOf('/', 1);
            post = slash > 0;
            String slug = e.path.substring(1, post ? slash : e.path.length());
            String author = e.author.isEmpty() ? slug : e.author;
            color = AVATARS[Math.floorMod(slug.hashCode(), AVATARS.length)];
            initials = initials(author);
            String heading = e.title.isEmpty() ? (post ? "Публикация" : author) : e.title;
            String subtitle = post ? author : "Страница автора";
            if (e.duration > 0) time = PlayerHud.clock(e.position) + "  /  " + PlayerHud.clock(e.duration);
            else time = e.position > 0 ? PlayerHud.clock(e.position) : "";
            progress = e.duration > 0 ? (float) e.position / e.duration : 0;
            if (!time.isEmpty()) {
                subtitle = author + (e.duration > 0 && e.position == e.duration ? "   ·   Просмотрено" : "   ·   Видео");
            }
            float width = time.isEmpty() ? 672 : 482;
            title = shorten(heading, 18, medium, width);
            detail = shorten(subtitle, 14, Typeface.DEFAULT, width);
        }
    }

    LibraryView(Context context) {
        super(context);
        setVisibility(GONE);
        setClickable(true);
        setFocusable(false);
        fill.setStrokeJoin(Paint.Join.ROUND);
        fill.setStrokeCap(Paint.Cap.ROUND);
        favoriteIcon.moveTo(0, 9);
        favoriteIcon.cubicTo(-3, 6, -10, 2, -10, -3);
        favoriteIcon.cubicTo(-10, -8, -3, -10, 0, -5.6f);
        favoriteIcon.cubicTo(3, -10, 10, -8, 10, -3);
        favoriteIcon.cubicTo(10, 2, 3, 6, 0, 9);
        favoriteIcon.close();
        historyIcon.addArc(-8.5f, -9, 9.5f, 9, 198, 320);
        historyIcon.moveTo(-9.4f, -7);
        historyIcon.lineTo(-8.3f, -2.5f);
        historyIcon.lineTo(-3.7f, -3.5f);
        historyIcon.moveTo(.5f, -5);
        historyIcon.lineTo(.5f, 0);
        historyIcon.lineTo(4, 2.4f);
        play.moveTo(-3.5f, -6.4f);
        play.lineTo(6.6f, 0);
        play.lineTo(-3.5f, 6.4f);
        play.close();
    }

    void setListener(IntConsumer listener) {
        this.listener = listener;
    }

    void show(List<Library.Entry> entries, boolean favorites, int selected) {
        if (this.favorites != favorites) first = 0;
        this.favorites = favorites;
        touched = -1;
        rows.clear();
        for (Library.Entry e : entries) {
            if (e != null && !e.path.isEmpty()) rows.add(new Row(e));
        }
        select(selected);
        setVisibility(VISIBLE);
    }

    int index() {
        return selected;
    }

    Library.Entry current() {
        return rows.isEmpty() ? null : rows.get(selected).entry;
    }

    boolean move(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return false;
        int delta = switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP -> -1;
            case KeyEvent.KEYCODE_DPAD_DOWN -> 1;
            case KeyEvent.KEYCODE_PAGE_UP -> -PAGE;
            case KeyEvent.KEYCODE_PAGE_DOWN -> PAGE;
            default -> 0;
        };
        if (!rows.isEmpty() && delta != 0) select(selected + delta);
        return true;
    }

    private void select(int value) {
        selected = Math.max(0, Math.min(value, rows.size() - 1));
        first = Math.max(0, Math.min(first, rows.size() - PAGE));
        if (selected < first) first = selected;
        if (selected >= first + PAGE) first = selected - PAGE + 1;
        count = rows.isEmpty() ? "" : (selected + 1) + " из " + rows.size();
        String header = favorites ? "Избранное" : "История";
        setContentDescription(rows.isEmpty() ? header : header + ", " + count + ", " + rows.get(selected).title);
        invalidate();
    }

    private static String initials(String value) {
        StringBuilder letters = new StringBuilder(4);
        boolean start = true;
        for (int i = 0; i < value.length();) {
            int point = value.codePointAt(i);
            i += Character.charCount(point);
            if (!Character.isLetterOrDigit(point)) {
                start = true;
            } else if (start) {
                letters.appendCodePoint(Character.toUpperCase(point));
                if (letters.codePointCount(0, letters.length()) == 2) break;
                start = false;
            }
        }
        return letters.length() == 0 ? "B" : letters.toString();
    }

    private String shorten(String s, float size, Typeface type, float width) {
        text.setTextSize(size);
        text.setTypeface(type);
        return TextUtils.ellipsize(s, text, width, TextUtils.TruncateAt.END).toString();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float margin = 67 * getResources().getDisplayMetrics().density;
        scale = Math.max(0, Math.min((w - margin) / 893, h / 540f));
        dx = margin + (w - margin - scale * 893) / 2;
        dy = (h - scale * 540) / 2;
    }

    private void box(Canvas c, float x, float y, float w, float h, float radius, int color) {
        fill.setColor(color);
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, fill);
    }

    private void label(Canvas c, String value, float x, float cy, float size,
                       int color, Typeface type, Paint.Align align) {
        text.setTextAlign(align);
        text.setColor(color);
        text.setTypeface(type);
        text.setTextSize(size);
        c.drawText(value, x, cy - (text.ascent() + text.descent()) / 2, text);
    }

    private void symbol(Canvas c, float x, float y, float zoom) {
        c.save();
        c.translate(x, y);
        c.scale(zoom, zoom);
        fill.setColor(ACCENT);
        fill.setStrokeWidth(1.9f);
        fill.setStyle(Paint.Style.STROKE);
        c.drawPath(favorites ? favoriteIcon : historyIcon, fill);
        fill.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private float rail;
    void slide(float progress) {
        rail=progress;
        if(getVisibility()==VISIBLE)invalidate();
    }
    private float shift(){
        return RailMotion.shift(rail)*getResources().getDisplayMetrics().density/Math.max(.001f,scale);
    }

    private void row(Canvas c, Row row, float y, boolean focus) {
        float right = RIGHT - shift();
        float middle = y + HEIGHT / 2f;
        int foreground = focus ? INK : LIGHT;
        int secondary = focus ? DARK_MUTED : MUTED;
        box(c, LEFT, y, right - LEFT, HEIGHT, 14, focus ? LIGHT : 0xff1d2024);
        fill.setColor(row.color);
        c.drawCircle(LEFT + 40, middle, 23, fill);
        label(c, row.initials, LEFT + 40, middle, 18, LIGHT, medium, Paint.Align.CENTER);
        c.save();
        c.clipRect(LEFT + 77, y, right - (row.time.isEmpty() ? 65 : 248), y + HEIGHT);
        label(c, row.title, LEFT + 80, middle - 11, 18, foreground, medium, Paint.Align.LEFT);
        label(c, row.detail, LEFT + 80, middle + 13, 14, secondary, Typeface.DEFAULT, Paint.Align.LEFT);
        c.restore();
        if (!row.time.isEmpty()) {
            boolean bar = row.entry.duration > 0;
            label(c, row.time, right - 81, middle - (bar ? 7 : 0), 14, secondary, medium, Paint.Align.RIGHT);
            if (bar) {
                box(c, right - 239, middle + 9, 158, 4, 2, focus ? 0xffd0d2d7 : 0xff3c4047);
                if (row.progress > 0) box(c, right - 239, middle + 9, 158 * row.progress, 4, 2, ACCENT);
            }
        }
        c.save();
        c.translate(right - 38, middle);
        fill.setColor(focus ? ACCENT : 0xff303339);
        c.drawCircle(0, 0, 17, fill);
        fill.setColor(focus ? INK : LIGHT);
        if (!row.time.isEmpty()) c.drawPath(play, fill);
        else {
            fill.setStrokeWidth(2);
            c.drawLine(-2, -5, 3, 0, fill);
            c.drawLine(3, 0, -2, 5, fill);
        }
        c.restore();
    }

    private void empty(Canvas c) {
        fill.setColor(0xff211c1a);
        c.drawCircle(CENTER, 211, 53, fill);
        fill.setColor(0xff36231c);
        c.drawCircle(CENTER, 211, 40, fill);
        symbol(c, CENTER, 211, 1.9f);
        label(c, favorites ? "В избранном пока пусто" : "История пока пуста",
                CENTER, 304, 24, LIGHT, medium, Paint.Align.CENTER);
        label(c, favorites ? "Удерживайте ОК на карточке автора или публикации,"
                        : "Здесь появятся открытые авторы и публикации.",
                CENTER, 342, 16, MUTED, Typeface.DEFAULT, Paint.Align.CENTER);
        label(c, favorites ? "чтобы сохранить её для быстрого доступа."
                        : "Вы сможете вернуться к видео с места остановки.",
                CENTER, 365, 16, MUTED, Typeface.DEFAULT, Paint.Align.CENTER);
    }

    private void hint(Canvas c, float x, float w, String key, String title) {
        box(c, x, 496, w, 24, 6, 0xff2c2f34);
        label(c, key, x + w / 2, 508, key.equals("←") ? 16 : 13, LIGHT, medium, Paint.Align.CENTER);
        label(c, title, x + w + 9, 508, 14, MUTED, Typeface.DEFAULT, Paint.Align.LEFT);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawColor(INK);
        if (scale <= 0) return;
        c.save();
        c.translate(dx, dy);
        c.scale(scale, scale);
        float slide = shift();
        c.translate(slide,0);
        symbol(c, LEFT + 13, 44, 1.25f);
        label(c, favorites ? "Избранное" : "История", LEFT + 41, 44, 28, LIGHT,
                Typeface.DEFAULT_BOLD, Paint.Align.LEFT);
        if(rail==0) hint(c, LEFT, 31, "←", "Меню");
        if (rows.isEmpty()) {
            c.translate(-slide/2,0);
            empty(c);
        } else {
            label(c, count, RIGHT - slide, 44, 15, MUTED, medium, Paint.Align.RIGHT);
            for (int i = 0; i < PAGE && first + i < rows.size(); i++) {
                row(c, rows.get(first + i), TOP + i * STRIDE, first + i == selected && rail==0);
            }
            if (rows.size() > PAGE) {
                float height = PAGE * STRIDE - (STRIDE - HEIGHT);
                float thumb = height * PAGE / rows.size();
                float top = TOP + (height - thumb) * first / (rows.size() - PAGE);
                box(c, RIGHT - slide + 12, TOP, 3, height, 1.5f, 0xff27292d);
                box(c, RIGHT - slide + 12, top, 3, thumb, 1.5f, 0xff727680);
            }
            if(rail==0) hint(c, 146, 34, "ОК", "Открыть");
            if(rail==0) hint(c, 285, 116, "Удержать ОК",
                    favorites ? "Убрать из избранного" : "Добавить в избранное или убрать из него");
        }
        c.restore();
        if(rail>0)c.drawColor(RailMotion.dim(rail));
    }

    private int hit(MotionEvent event) {
        if (scale <= 0 || rail>0) return -1;
        float x = (event.getX() - dx) / scale;
        float y = (event.getY() - dy) / scale - TOP;
        if (x < LEFT || x > RIGHT || y < 0 || y >= PAGE * STRIDE || y % STRIDE >= HEIGHT) return -1;
        int i = first + (int) (y / STRIDE);
        return i < rows.size() ? i : -1;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> touched = hit(event);
            case MotionEvent.ACTION_MOVE -> {
                if (hit(event) != touched) touched = -1;
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> touched = -1;
            case MotionEvent.ACTION_UP -> {
                if (touched >= 0 && hit(event) == touched) {
                    select(touched);
                    performClick();
                }
                touched = -1;
            }
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (listener == null || rows.isEmpty()) return false;
        listener.accept(selected);
        return true;
    }
}
