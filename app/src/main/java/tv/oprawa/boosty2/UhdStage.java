package tv.oprawa.boosty2;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;

/** The native catalog is vector content. The WebView and player keep their own surfaces. */
final class UhdStage extends FrameLayout implements SurfaceHolder.Callback2 {
    private SurfaceView output;
    private boolean ready, enabled, failed;
    private final int background;
    private final Runnable refresh = () -> {
        if (enabled && ready && !failed && isShown() && hasWindowFocus()) invalidate();
    };

    @SuppressWarnings("deprecation")
    UhdStage(Activity owner, int background) {
        super(owner);
        this.background = background;
        setBackgroundColor(background);
        DisplayMetrics m = owner.getResources().getDisplayMetrics();
        Display.Mode mode = owner.getWindowManager().getDefaultDisplay().getMode();
        if (!UhdPolicy.supported(Build.DEVICE,Build.MODEL,m.widthPixels,m.heightPixels,
                mode.getPhysicalWidth(),mode.getPhysicalHeight())) return;
        output = new SurfaceView(owner);
        output.setZOrderOnTop(true);
        output.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        output.setVisibility(GONE);
        output.getHolder().setFixedSize(3840,2160);
        output.getHolder().addCallback(this);
    }

    View content() {
        if (output == null) return this;
        FrameLayout root = new FrameLayout(getContext());
        root.addView(output,-1,-1);
        root.addView(this,-1,-1);
        return root;
    }

    void catalog(boolean show) {
        if (output == null || (show && failed) || enabled == show) return;
        removeCallbacks(refresh);
        enabled = show;
        ready = false;
        output.setVisibility(show ? VISIBLE : GONE);
        invalidate();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { ready = false; }
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height) {
        if (width != 3840 || height != 2160) { fallback(); return; }
        ready = true;
        invalidate();
        requestFirstFrames();
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        ready = false;
        removeCallbacks(refresh);
        invalidate();
    }
    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) { invalidate(); }

    private void requestFirstFrames() {
        removeCallbacks(refresh);
        if (!enabled || !ready || failed || !isShown() || !hasWindowFocus()) return;
        invalidate();
        postDelayed(refresh,160);
        postDelayed(refresh,450);
        postDelayed(refresh,900);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) requestFirstFrames(); else removeCallbacks(refresh);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
    }

    @Override public void onDescendantInvalidated(View child,View target) {
        super.onDescendantInvalidated(child,target);
        if (enabled && !(child instanceof WebView)) invalidate();
    }

    private void fallback() {
        failed = true;
        ready = false;
        post(() -> catalog(false));
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long time) {
        if (enabled && child instanceof WebView && child.getAlpha() == 0f) return false;
        return super.drawChild(canvas,child,time);
    }

    // NativeCatalog has a solid background. Settings and library start with
    // drawColor(). Avoid a second 8.3 MP fill only when such a page covers the frame.
    private boolean hasOpaquePage() {
        for (int i=0; i<getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility()!=VISIBLE ||
                !(child instanceof NativeCatalog || child instanceof LibraryView || child instanceof SettingsView)) continue;
            if (child.getAlpha()==1f && child.getLeft()==0 && child.getTop()==0 &&
                child.getWidth()==getWidth() && child.getHeight()==getHeight() &&
                child.getMatrix().isIdentity() && child.getClipBounds()==null && child.getAnimation()==null) return true;
        }
        return false;
    }

    @Override protected void dispatchDraw(Canvas window) {
        if (enabled && ready && !failed && output.getHolder().getSurface().isValid()) {
            if (getWidth()!=1920 || getHeight()!=1080) fallback();
            else try {
                SurfaceHolder holder = output.getHolder();
                Canvas frame = holder.lockHardwareCanvas();
                try {
                    if (frame.getWidth()==3840 && frame.getHeight()==2160) {
                        if (!hasOpaquePage()) frame.drawColor(background);
                        int save = frame.save();
                        try {
                            frame.scale(2f,2f);
                            super.dispatchDraw(frame);
                        } finally { frame.restoreToCount(save); }
                        return;
                    }
                    fallback();
                } finally { holder.unlockCanvasAndPost(frame); }
            } catch (RuntimeException | OutOfMemoryError problem) {
                Log.w("UhdStage","Using standard window",problem);
                fallback();
            }
        }
        super.dispatchDraw(window);
    }
}
