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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The dialog owns focus and scrolling. Playback and cancellation belong to the caller. */
final class PlayerMenu {
    private static final int PAPER = 0xfff8f9fa, INK = 0xff0b0c0e, MUTED = 0xffb7bbc1;
    private static final int ACCENT = 0xffff702e, SOFT = 0xffe0e2e6;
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
        view.setSingleLine();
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
        int top = dp(62), bottom = dp(46), step = dp(46);
        int fits = Math.max(1, (limit - top - bottom) / step);
        int page = Math.min(count, fits);
        int margin = dp(26);
        int panelWidth = Math.max(1, Math.min(dp(368), width - margin * 2));
        int panelHeight = Math.min(limit, top + bottom + step * page);

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable backdrop = shape(0xfa16181c, 20);
        backdrop.setStroke(Math.max(1,dp(1)), 0xff313439);
        panel.setBackground(backdrop);
        panel.setPadding(dp(13), 0, dp(13), 0);
        LinearLayout head = new LinearLayout(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(10), 0, dp(10), 0);
        TextView heading = label(title, 21, PAPER);
        heading.setAutoSizeTextTypeUniformWithConfiguration(16, 21, 1, TypedValue.COMPLEX_UNIT_DIP);
        head.addView(heading, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        TextView counter = label("", 13, MUTED);
        counter.setPadding(dp(10), 0, 0, 0);
        head.addView(counter, WRAP_CONTENT, MATCH_PARENT);
        panel.addView(head, MATCH_PARENT, top);

        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setSmoothScrollingEnabled(false);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, MATCH_PARENT, WRAP_CONTENT);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        TextView help = label("ОК   Выбрать       ·       Назад   Отмена", 13, MUTED);
        help.setGravity(Gravity.CENTER);
        panel.addView(help, MATCH_PARENT, bottom);

        TextView[] rows = new TextView[count];
        for (int i=0; i<count; i++) {
            final int index = i;
            boolean marked = i == current;
            TextView row = rows[i] = label(items.get(i), 17, marked ? PAPER : SOFT);
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            row.setPadding(dp(16), 0, dp(16), 0);
            row.setAutoSizeTextTypeUniformWithConfiguration(14, 17, 1, TypedValue.COMPLEX_UNIT_DIP);
            GradientDrawable rest = shape(marked ? 0xff292c31 : Color.TRANSPARENT, 11);
            GradientDrawable focus = shape(PAPER, 11);
            row.setBackground(rest);
            if (marked) {
                GradientDrawable dot = shape(ACCENT, 5);
                dot.setBounds(0,0,dp(9),dp(9));
                row.setCompoundDrawablePadding(dp(10));
                row.setCompoundDrawablesRelative(null,null,dot,null);
                row.setSelected(true);
            }
            row.setOnFocusChangeListener((v,focused) -> {
                row.setBackground(focused ? focus : rest);
                row.setTextColor(focused ? INK : marked ? PAPER : SOFT);
                if (!focused) return;
                counter.setText(String.format(java.util.Locale.ROOT,"%d / %d",index+1,count));
                int y = scroll.getScrollY();
                if (index * step < y) scroll.scrollTo(0,index*step);
                else if ((index+1)*step > y + page*step) scroll.scrollTo(0,(index+1-page)*step);
            });
            row.setOnClickListener(v -> {
                if (!dialog.isShowing()) return;
                dialog.dismiss();
                select.accept(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT,step-dp(4));
            lp.topMargin = dp(2);
            lp.bottomMargin = dp(4)-lp.topMargin;
            list.addView(row,lp);
        }

        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setDimAmount(.38f);
        window.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        WindowManager.LayoutParams params = window.getAttributes();
        params.x = margin;
        params.width = panelWidth;
        params.height = panelHeight;
        window.setAttributes(params);
        if (count > 0) {
            rows[start].requestFocus();
            dialog.setOnShowListener(d -> {
                rows[start].requestFocus();
                scroll.scrollTo(0,Math.max(0,Math.min(count-page,start-page/2))*step);
            });
        }
        dialog.setOnKeyListener((d,key,event) -> {
            int delta = switch (key) {
                case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> -1;
                case KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> 1;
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
