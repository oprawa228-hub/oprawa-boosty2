package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.IntConsumer;

/** Full-screen settings. The activity owns persistence, confirmation and navigation. */
@SuppressLint("ViewConstructor")
final class SettingsView extends View {
    private static final String[] ROWS = {
            "Открывать при запуске", "Сохранять историю", "Очистить историю",
            "Загрузки", "Обновить каталог", "Аккаунт на сайте Boosty", "Выйти из приложения"
    };
    private static final String[] HINTS = {
            "Нажимайте ОК, чтобы выбрать раздел для следующего запуска.",
            "Выберите, запоминать ли просмотренные видео на этом устройстве.",
            "Удалятся история и позиции просмотра на этом устройстве. Избранное останется.",
            "Здесь доступны файлы, которые вы скачали через сайт в приложении.",
            "Приложение заново загрузит каталог с сайта Boosty.",
            "На сайте Boosty можно войти или сменить аккаунт.",
            "Приложение закроется. Вы останетесь в аккаунте Boosty."
    };
    private static final String[] SECTIONS = {"Главная", "Подписки", "Видео"};
    private static final String VERSION = "Boosty  " + BuildConfig.VERSION_NAME;
    private static final int BG = 0xff101113, PANEL = 0xff191b1e, ROW = 0xff202225;
    private static final int WHITE = 0xfff8f9fa, INK = 0xff0b0c0e, MUTED = 0xffb7bbc1;
    private static final int ORANGE = 0xffff652e, KEY = 0xff32353a;
    private static final float LEFT = 32, RIGHT = 495, ROW_HEIGHT = 43;
    private static final int[] TOPS = {111, 159, 207, 255, 325, 373, 421};

    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final float railWidth, fontScale;
    private float scale = 1, startX, startY;
    private int selected, startup = 1, touched = -1;
    private boolean history;
    private IntConsumer listener;

    SettingsView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        railWidth = 67 * density;
        fontScale = Math.min(1.25f, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16,
                getResources().getDisplayMetrics()) / (16 * density));
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeWidth(1.8f);
        setVisibility(GONE);
        setClickable(true);
        setFocusable(false);
    }

    void setListener(IntConsumer listener) {
        this.listener = listener;
    }

    void show(int startupSection, boolean historyEnabled, int selected) {
        startup = startupSection >= 1 && startupSection <= SECTIONS.length ? startupSection : 1;
        history = historyEnabled;
        touched = -1;
        select(selected);
        setVisibility(VISIBLE);
    }

    int index() { return selected; }

    boolean move(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return false;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && selected > 0) select(selected - 1);
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && selected < ROWS.length - 1) select(selected + 1);
        return true;
    }

    private void select(int item) {
        selected = Math.max(0, Math.min(ROWS.length - 1, item));
        String value = selected == 0 ? ", " + SECTIONS[startup - 1]
                : selected == 1 ? (history ? ", включено" : ", выключено") : "";
        setContentDescription(ROWS[selected] + value + ". " + HINTS[selected]);
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        // Keep the 67dp rail outside the 893 x 540 content area at any screen density.
        scale = Math.max(.001f, Math.min((w - railWidth) / 893f, h / 540f));
        startX = railWidth + (w - railWidth - 893 * scale) / 2;
        startY = (h - 540 * scale) / 2;
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        brush.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, brush);
    }

    private void label(Canvas c, String text, float x, float y, float width, float size,
                       int color, Paint.Align align, boolean strong) {
        brush.setColor(color);
        brush.setTypeface(strong ? medium : Typeface.DEFAULT);
        brush.setTextAlign(align);
        brush.setTextSize(size * fontScale);
        float measured = brush.measureText(text);
        if (measured > width) brush.setTextSize(brush.getTextSize() * width / measured);
        c.drawText(text, x, y - (brush.ascent() + brush.descent()) / 2, brush);
    }

    private void key(Canvas c, float cy, String key, String action) {
        box(c, 545, cy - 14, 649, cy + 14, 8, KEY);
        label(c, key, 597, cy, 92, 13, WHITE, Paint.Align.CENTER, true);
        label(c, action, 662, cy, 184, 15, WHITE, Paint.Align.LEFT, false);
    }

    private float rail;
    void slide(float progress) {
        rail=progress;
        if(getVisibility()==VISIBLE)invalidate();
    }
    private float shift(){
        return RailMotion.shift(rail)*getResources().getDisplayMetrics().density/Math.max(.001f,scale);
    }

    private void drawRow(Canvas c, int item) {
        float top = TOPS[item], cy = top + ROW_HEIGHT / 2;
        boolean focus = selected == item && rail==0;
        int detail = focus ? INK : MUTED;
        box(c, LEFT, top, RIGHT, top + ROW_HEIGHT, 11, focus ? WHITE : ROW);
        label(c, ROWS[item], LEFT + 17, cy, item == 0 ? 260 : 377, 16,
                focus ? INK : WHITE, Paint.Align.LEFT, true);
        if (item == 1) {
            float cx = RIGHT - 38;
            box(c, cx - 21, cy - 11.5f, cx + 21, cy + 11.5f, 11.5f,
                    history ? ORANGE : (focus ? 0xff797f86 : 0xff565b62));
            brush.setColor(WHITE);
            c.drawCircle(cx + (history ? 9.5f : -9.5f), cy, 8.5f, brush);
        } else {
            if (item == 0) {
                label(c, SECTIONS[startup - 1], RIGHT - 43, cy, 127, 15, detail, Paint.Align.RIGHT, true);
            }
            float x = RIGHT - 22;
            brush.setColor(detail);
            c.drawLine(x - 3, cy - 5, x + 2, cy, brush);
            c.drawLine(x + 2, cy, x - 3, cy + 5, brush);
        }
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawColor(BG);
        c.save();
        c.translate(startX, startY);
        c.scale(scale, scale);
        float slide = shift();
        c.translate(slide,0);
        label(c, "Настройки", LEFT, 46, 420, 29, WHITE, Paint.Align.LEFT, true);
        label(c, VERSION, 861 - slide, 46, 350, 15, MUTED, Paint.Align.RIGHT, true);
        label(c, "На этом устройстве", LEFT, 89, 420, 16, WHITE, Paint.Align.LEFT, true);
        label(c, "Приложение", LEFT, 308, 420, 16, WHITE, Paint.Align.LEFT, true);
        for (int i = 0; i < ROWS.length; i++) drawRow(c, i);
        if (rail < .45f) {
            c.save();
            c.clipRect(525,80,861-slide,463);
            box(c, 525, 80, 861, 463, 17, PANEL);
            label(c, "В каталоге", 545, 99, 292, 16, ORANGE, Paint.Align.LEFT, true);
            key(c, 127, "ОК", "Открыть карточку");
            key(c, 159, "Удержать ОК", "Избранное");
            brush.setColor(KEY);
            c.drawRect(545, 182, 841, 183, brush);
            label(c, "В плеере Oprawa", 545, 199, 292, 16, ORANGE, Paint.Align.LEFT, true);
            key(c, 226, "ОК", "Открыть панель, выбрать");
            key(c, 257, "←     →", "Выбор кнопки на панели");
            key(c, 288, "←     →", "Без панели — перемотка");
            key(c, 319, "↑ затем ← →", "Выбор времени на шкале");
            key(c, 350, "ОК на шкале", "Применить перемотку");
            key(c, 381, "↓", "К панели или скрыть её");
            key(c, 412, "Назад", "Отмена, закрытие, выход");
            key(c, 443, "Удержать ОК", "Статистика видео");
            if(rail>0) box(c,525,80,861,463,0,(Math.round(255*rail/.45f)<<24)|(BG&0xffffff));
            c.restore();
        }
        if(rail==0){
            box(c, LEFT, 489, LEFT + 31, 515, 7, KEY);
            label(c, "←", LEFT + 15.5f, 502, 29, 16, WHITE, Paint.Align.CENTER, true);
            label(c, "Меню", LEFT + 40, 502, 54, 14, MUTED, Paint.Align.LEFT, true);
            brush.setColor(KEY);
            c.drawRect(140, 492, 141, 512, brush);
            label(c, HINTS[selected], 157, 502, 704, 15, MUTED, Paint.Align.LEFT, false);
        }
        c.restore();
        if(rail>0)c.drawColor(RailMotion.dim(rail));
    }

    private int rowAt(MotionEvent e) {
        if(rail>0)return -1;
        float x = (e.getX() - startX) / scale, y = (e.getY() - startY) / scale;
        if (x < LEFT || x > RIGHT) return -1;
        for (int i = 0; i < ROWS.length; i++) {
            if (y >= TOPS[i] && y < TOPS[i] + ROW_HEIGHT) return i;
        }
        return -1;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> touched = rowAt(event);
            case MotionEvent.ACTION_MOVE -> {
                if (rowAt(event) != touched) touched = -1;
            }
            case MotionEvent.ACTION_UP -> {
                int target = touched;
                touched = -1;
                if (target >= 0 && target == rowAt(event)) {
                    select(target);
                    performClick();
                }
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> touched = -1;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (listener == null) return false;
        listener.accept(selected);
        return true;
    }
}
