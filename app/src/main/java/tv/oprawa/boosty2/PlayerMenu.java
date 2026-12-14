package tv.oprawa.boosty2;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The dialog owns focus and scrolling. Playback and cancellation belong to the caller. */
final class PlayerMenu {
    private static final int PAPER = 0xfff7f8f9, INK = 0xff101214;
    private static final int BUTTON = 0xff25272b, SHEET = 0xfa121417;
    private final Activity activity;
    private final float density;
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static Dialog create(Activity a, String title, List<String> items, int current, IntConsumer select) {
        return new PlayerMenu(a).build(title,items,current,select);
    }

    private PlayerMenu(Activity a) {
        activity = a;
        density = a.getResources().getDisplayMetrics().density;
    }

    private int dp(int value) { return Math.round(density * value); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setTypeface(medium);
        view.setMaxLines(1);
        view.setIncludeFontPadding(false);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private Dialog build(String title, List<String> items, int current, IntConsumer select) {
        Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setTitle(title);
        View decor = activity.getWindow().getDecorView();
        DisplayMetrics display = activity.getResources().getDisplayMetrics();
        int width = decor.getWidth() > 0 ? decor.getWidth() : display.widthPixels;
        int height = decor.getHeight() > 0 ? decor.getHeight() : display.heightPixels;
        int count = items.size(), start = current >= 0 && current < count ? current : 0;
        int limit = (int) (height * .85f);
        int top = dp(55), bottom = dp(17), step = dp(46);
        int fits = Math.min(7, Math.max(1, (limit - top - bottom) / step));
        int page = Math.min(count, fits);
        int margin = dp(36);
        String kind = title == null ? "" : title.trim().toLowerCase(java.util.Locale.ROOT);
        int size = kind.startsWith("скорость") ? 278 : kind.startsWith("качество") ? 336 : 338;
        int panelWidth = Math.max(1, Math.min(dp(size), width - margin * 2));
        int panelHeight = Math.min(limit, top + bottom + step * page);

        FrameLayout screen = new FrameLayout(activity);
        screen.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x08000000, 0x1d000000, 0x80000000}));
        screen.setOnClickListener(v -> dialog.cancel());
        screen.setFocusable(false);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(SHEET, 21));
        panel.setPadding(dp(17), 0, dp(17), bottom);
        panel.setClickable(true);
        panel.setFocusable(false);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(panelWidth, panelHeight,
                Gravity.END | Gravity.CENTER_VERTICAL);
        placement.setMarginEnd(margin);
        screen.addView(panel, placement);
        TextView heading = label(title, 21, PAPER);
        heading.setPadding(dp(8),dp(5),dp(7),0);
        heading.setAutoSizeTextTypeUniformWithConfiguration(15, 21, 1, TypedValue.COMPLEX_UNIT_DIP);
        panel.addView(heading, MATCH_PARENT, top);

        FrameLayout viewport = new FrameLayout(activity);
        panel.addView(viewport, new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setSmoothScrollingEnabled(false);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, MATCH_PARENT, WRAP_CONTENT);
        FrameLayout.LayoutParams listArea = new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT);
        if (count > page) listArea.setMarginEnd(dp(10));
        viewport.addView(scroll, listArea);
        if (count > page) {
            int heightPx = step * page - dp(3);
            int thumbPx = Math.max(dp(18), Math.round(heightPx * (float)page / count));
            View track = new View(activity);
            track.setBackground(shape(0x33ffffff,2));
            viewport.addView(track, new FrameLayout.LayoutParams(dp(3),heightPx,Gravity.END | Gravity.TOP));
            View thumb = new View(activity);
            thumb.setBackground(shape(PAPER,2));
            viewport.addView(thumb, new FrameLayout.LayoutParams(dp(3),thumbPx,Gravity.END | Gravity.TOP));
            scroll.setOnScrollChangeListener((v,x,y,oldX,oldY) ->
                    thumb.setTranslationY((heightPx - thumbPx) * (float)y / (step * (count - page))));
        }

        View[] rows = new View[count];
        for (int i=0; i<count; i++) {
            final int index = i;
            boolean marked = i == current;
            LinearLayout row = new LinearLayout(activity);
            rows[i] = row;
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            row.setPadding(dp(13), 0, dp(13), 0);
            TextView name = label(items.get(i), 16, PAPER);
            name.setMaxLines(2);
            name.setAutoSizeTextTypeUniformWithConfiguration(13, 16, 1, TypedValue.COMPLEX_UNIT_DIP);
            row.addView(name, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
            GradientDrawable rest = shape(marked ? BUTTON : Color.TRANSPARENT, 11);
            GradientDrawable focus = shape(PAPER, 11);
            row.setBackground(rest);
            TextView check = marked ? label("✓", 18, PAPER) : null;
            if (marked) {
                check.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.addView(check,dp(25),MATCH_PARENT);
                row.setSelected(true);
            }
            row.setOnFocusChangeListener((v,focused) -> {
                row.setBackground(focused ? focus : rest);
                name.setTextColor(focused ? INK : PAPER);
                if (check != null) check.setTextColor(focused ? INK : PAPER);
                if (!focused) return;
                scroll.scrollTo(0,Math.max(0,Math.min(count-page,index-page/2))*step);
            });
            row.setOnClickListener(v -> {
                if (!dialog.isShowing()) return;
                dialog.dismiss();
                select.accept(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT,dp(43));
            lp.bottomMargin = step-lp.height;
            list.addView(row,lp);
        }

        dialog.setContentView(screen);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setLayout(MATCH_PARENT,MATCH_PARENT);
        if (count > 0) {
            rows[start].requestFocus();
            dialog.setOnShowListener(d -> rows[start].requestFocus());
            // The first focus request can run before ScrollView knows its content height.
            scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB) -> {
                if (b-t == oldB-oldT) return;
                int focused = list.indexOfChild(dialog.getCurrentFocus());
                int index = focused >= 0 ? focused : start;
                scroll.scrollTo(0,Math.max(0,Math.min(count-page,index-page/2))*step);
            });
        }
        dialog.setOnKeyListener((d,key,event) -> {
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) dialog.cancel();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            int delta = switch (key) {
                case KeyEvent.KEYCODE_DPAD_UP -> -1;
                case KeyEvent.KEYCODE_DPAD_DOWN -> 1;
                default -> 0;
            };
            if (delta == 0) return false; // Native OK and Back preserve click/cancel semantics.
            if (event.getAction() == KeyEvent.ACTION_DOWN && count > 0) {
                int here = list.indexOfChild(dialog.getCurrentFocus());
                int next = here < 0 ? start : Math.max(0,Math.min(count-1,here+delta));
                rows[next].requestFocus();
            }
            return true;
        });
        return dialog;
    }

}
