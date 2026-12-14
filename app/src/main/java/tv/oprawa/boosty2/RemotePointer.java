package tv.oprawa.boosty2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import static android.view.KeyEvent.*;

final class RemotePointer extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private View surface;
    private float x, y;
    private final Runnable notifySite = this::hover;
    private int direction;
    private long started, lastMove, lastScroll;
    private final Runnable disappear = () -> setAlpha(0f);
    private final Runnable travel = new Runnable() {
        @Override public void run() {
            if (direction == 0) return;
            long now = SystemClock.uptimeMillis();
            float speed = Math.min(850, 200 + (now - started) * 0.9f);
            step(direction, speed * Math.min(40, now - lastMove) / 1000f);
            lastMove = now;
            postOnAnimation(this);
        }
    };

    RemotePointer(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        setAlpha(0f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void attach(View target) {
        stop();
        surface = target;
        x = y = -1;
    }

    void centerClick() {
        stop();
        x = y = -1;
        bound();
        long now = SystemClock.uptimeMillis();
        touch(now, now, MotionEvent.ACTION_DOWN, x, y);
        touch(now, now, MotionEvent.ACTION_UP, x, y);
    }

    void stop() {
        release();
        removeCallbacks(notifySite);
        removeCallbacks(disappear);
        disappear.run();
    }

    void release() {
        if (direction != 0) {
            removeCallbacks(notifySite);
            postDelayed(notifySite, 45);
        }
        direction = 0;
        removeCallbacks(travel);
    }

    private void bound() {
        View stage = (View) getParent();
        if (stage == null || stage.getWidth() == 0 || stage.getHeight() == 0) return;
        if (x < 0 || y < 0) {
            x = stage.getWidth() / 2f;
            y = stage.getHeight() / 2f;
        }
        x = Math.min(stage.getWidth() - 2, Math.max(2, x));
        y = Math.min(stage.getHeight() - 2, Math.max(2, y));
    }

    void display() {
        bound();
        setTranslationX(x - getWidth() / 2f);
        setTranslationY(y - getHeight() / 2f);
        setAlpha(1f);
        removeCallbacks(disappear);
        postDelayed(disappear, 3400);
    }

    void move(KeyEvent event) {
        int key = event.getKeyCode();
        if (direction == key) return;
        release();
        removeCallbacks(notifySite);
        bound();
        direction = key;
        started = SystemClock.uptimeMillis();
        step(key, 9);
        lastMove = started + 180;
        postDelayed(travel, 180);
    }

    private void step(int key, float dp) {
        View stage = (View) getParent();
        if (stage == null) return;
        float delta = dp * density;
        if (key == KEYCODE_DPAD_LEFT) x -= delta;
        if (key == KEYCODE_DPAD_RIGHT) x += delta;
        if (key == KEYCODE_DPAD_UP) y -= delta;
        if (key == KEYCODE_DPAD_DOWN) y += delta;
        long now = SystemClock.uptimeMillis();
        if ((y < 0 || y >= stage.getHeight()) && now - lastScroll > 380 && surface instanceof android.webkit.WebView) {
            int sign = y < 0 ? -1 : 1;
            y = sign < 0 ? 2 : stage.getHeight() - 2;
            scroll(sign);
            lastScroll = now;
        }
        x = Math.max(2, x);
        y = Math.max(2, y);
        display();
    }

    private void hover() {
        long time = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x; c.y = y;
        MotionEvent event = MotionEvent.obtain(time, time, MotionEvent.ACTION_HOVER_MOVE, 1,
                new MotionEvent.PointerProperties[]{p}, new MotionEvent.PointerCoords[]{c},
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        surface.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    private void touch(long down, long when, int action, float px, float py) {
        MotionEvent e = MotionEvent.obtain(down, when, action, px, py, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        surface.dispatchTouchEvent(e);
        e.recycle();
    }

    void click() {
        removeCallbacks(notifySite);
        display();
        long now = SystemClock.uptimeMillis();
        touch(now, now, MotionEvent.ACTION_DOWN, x, y);
        touch(now, now, MotionEvent.ACTION_UP, x, y);
    }

    // One drag over the column under the cursor also works inside scrollable dialogs.
    void scroll(int sign) {
        if (!(surface instanceof android.webkit.WebView)) return;
        display();
        long now = SystemClock.uptimeMillis();
        float h = surface.getHeight();
        float start = h * (.50f + sign * .22f);
        float end = h - start;
        touch(now - 300, now - 300, MotionEvent.ACTION_DOWN, x, start);
        for (int i = 1; i <= 8; i++) {
            touch(now - 300, now - 300 + 25L * i, MotionEvent.ACTION_MOVE, x, start + (end - start) * i / 8);
        }
        touch(now - 300, now - 15, MotionEvent.ACTION_MOVE, x, end);
        touch(now - 300, now, MotionEvent.ACTION_UP, x, end);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(density, density);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(4.5f);
        ink.setColor(0xe5201610);
        canvas.drawCircle(0, 0, 9f, ink);
        ink.setStrokeWidth(2.5f);
        ink.setColor(0xffffffff);
        canvas.drawCircle(0, 0, 9f, ink);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0xfffc6327);
        canvas.drawCircle(0, 0, 5.5f, ink);
        ink.setColor(0xffffffff);
        canvas.drawCircle(0, 0, 1.8f, ink);
        canvas.restore();
    }
}
