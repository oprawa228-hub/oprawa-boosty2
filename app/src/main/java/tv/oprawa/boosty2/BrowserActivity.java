package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import static android.view.KeyEvent.*;
import static android.view.ViewGroup.LayoutParams.*;

public final class BrowserActivity extends Activity {
    private static final int PANEL = 0xff15161a, ORANGE = 0xffff7948, LIGHT = 0xfff5f6fa;
    private static final String[] TITLES = {"Назад", "Главная", "Лента", "Подписки", "Автор", "Обновить", "Прокрутка", "Выход"};
    private final TextView[] buttons = new TextView[TITLES.length];
    private FrameLayout stage;
    private LinearLayout bar;
    private TextView help, notice, origin;
    private WebView web;
    private RemotePointer pointer;
    private ProgressBar progress;
    private View video;
    private WebChromeClient.CustomViewCallback customDone;
    private boolean menu, scrolling, okHeld, longPress;
    private int selected = 2;
    private final Runnable hold = () -> {
        if (!okHeld) return;
        longPress = true;
        if (video != null) leaveVideo();
        else setMenu(!menu);
    };
    private final Runnable hideNotice = () -> notice.setVisibility(View.GONE);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
        createLayout();
        configureBrowser();
        if (state == null || web.restoreState(state) == null) web.loadUrl(Destinations.HOME);
        setMenu(false);
        hint("Стрелки двигают курсор     •     ОК нажимает     •     Удерживайте ОК для меню", 4300);
    }

    private void immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(5894);
        }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(String name, int size, int color) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private GradientDrawable chip(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(9));
        d.setColor(color);
        return d;
    }

    private void createLayout() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Color.BLACK);
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(13), 0, dp(13), 0);
        bar.setBackgroundColor(PANEL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.boosty_square);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));
        bar.addView(label("Boosty 2.0   №" + BuildConfig.VERSION_CODE, 14, ORANGE),
                new LinearLayout.LayoutParams(dp(114), MATCH_PARENT));
        for (int i = 0; i < buttons.length; i++) {
            final int item = i;
            TextView t = buttons[i] = label(TITLES[i], 14, LIGHT);
            t.setPadding(dp(10), 0, dp(10), 0);
            t.setOnClickListener(v -> activate(item));
            bar.addView(t, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(36)));
        }
        help = label("", 12, 0xffc7c9d4);
        bar.addView(help, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        shell.addView(bar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(48)));
        origin = label("", 14, Color.WHITE);
        origin.setBackgroundColor(0xff733715);
        origin.setVisibility(View.GONE);
        shell.addView(origin, MATCH_PARENT, dp(28));
        stage = new FrameLayout(this);
        shell.addView(stage, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        stage.addView(web, MATCH_PARENT, MATCH_PARENT);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ORANGE));
        stage.addView(progress, MATCH_PARENT, dp(4));
        notice = label("", 15, LIGHT);
        notice.setBackground(chip(0xf21a1b20));
        notice.setPadding(dp(18), dp(10), dp(18), dp(10));
        FrameLayout.LayoutParams info = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        info.bottomMargin = dp(78);
        stage.addView(notice, info);
        pointer = new RemotePointer(this);
        stage.addView(pointer, MATCH_PARENT, MATCH_PARENT);
        setContentView(shell);
        pointer.attach(web);
    }

    private void hint(String text, int ms) {
        notice.removeCallbacks(hideNotice);
        notice.setText(text);
        notice.setVisibility(View.VISIBLE);
        if (ms > 0) notice.postDelayed(hideNotice, ms);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureBrowser() {
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                if (!r.isForMainFrame()) return false;
                if ("https".equalsIgnoreCase(r.getUrl().getScheme())) return false;
                hint("Доступны только веб-страницы HTTPS", 3000);
                return true;
            }
            @Override public void onPageStarted(WebView w, String url, Bitmap icon) {
                String host = Uri.parse(url).getHost();
                boolean local = "boosty.to".equals(host);
                origin.setText(local ? "" : "Внешний сайт   ·   " + host);
                origin.setVisibility(local || video != null ? View.GONE : View.VISIBLE);
            }
            @Override public void onPageFinished(WebView w, String url) {
                CookieManager.getInstance().flush();
            }
            @Override public void onReceivedError(WebView w, WebResourceRequest r, WebResourceError error) {
                if (r.isForMainFrame()) hint("Страница недоступна. Удерживайте ОК и выберите «Обновить»", 7000);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView w, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
            }
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (video != null) { callback.onCustomViewHidden(); return; }
                video = view;
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                customDone = callback;
                setMenu(false);
                hideNotice.run();
                bar.setVisibility(View.GONE);
                origin.setVisibility(View.GONE);
                web.setVisibility(View.INVISIBLE);
                stage.addView(view, stage.indexOfChild(pointer), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
                view.requestFocus();
                pointer.attach(view);
                immersive();
            }
            @Override public void onHideCustomView() { leaveVideo(); }
        });
    }

    private void leaveVideo() {
        if (video == null) return;
        WebChromeClient.CustomViewCallback done = customDone;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stage.removeView(video);
        video = null;
        customDone = null;
        bar.setVisibility(View.VISIBLE);
        if (origin.length() > 0) origin.setVisibility(View.VISIBLE);
        web.setVisibility(View.VISIBLE);
        done.onCustomViewHidden();
        web.requestFocus();
        pointer.attach(web);
    }

    private void renderBar() {
        for (int i = 0; i < buttons.length; i++) {
            boolean active = menu && i == selected;
            buttons[i].setBackground(active ? chip(LIGHT) : null);
            buttons[i].setTextColor(active ? PANEL : scrolling && i == 6 ? ORANGE : LIGHT);
        }
        help.setText(menu ? "↓  К сайту" : scrolling ? "↕  Листать    ОК  Курсор" : "Удержать ОК  ·  Меню");
    }

    private void setMenu(boolean show) {
        menu = show;
        scrolling = false;
        hideNotice.run();
        if (show) pointer.stop();
        else {
            web.requestFocus();
            pointer.display();
        }
        renderBar();
    }

    private void activate(int item) {
        selected = item;
        setMenu(false);
        switch (item) {
            case 0 -> back();
            case 1 -> web.loadUrl(Destinations.HOME);
            case 2 -> web.loadUrl(Destinations.FEED);
            case 3 -> web.loadUrl(Destinations.FOLLOWING);
            case 4 -> openAuthor();
            case 5 -> web.reload();
            case 6 -> {
                scrolling = true;
                renderBar();
                hint("Вверх и вниз листают страницу. ОК вернёт курсор", 3200);
            }
            case 7 -> finish();
        }
    }

    private void openAuthor() {
        EditText text = new EditText(this);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        text.setHint("Имя после boosty.to/ или ссылка на запись");
        text.setSingleLine();
        text.setImeOptions(EditorInfo.IME_ACTION_GO);
        FrameLayout input = new FrameLayout(this);
        input.setPadding(dp(24), dp(10), dp(24), 0);
        input.addView(text, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Открыть на Boosty")
                .setView(input)
                .setPositiveButton("Открыть", null).setNegativeButton("Отмена", null).create();
        dialog.setOnShowListener(d -> {
            View open = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            open.setOnClickListener(v -> {
                String url = Destinations.fromInput(text.getText().toString());
                if (url == null) { text.setError("Укажите имя автора или ссылку https://boosty.to/…"); return; }
                dialog.dismiss();
                web.loadUrl(url);
            });
            text.setOnEditorActionListener((v, action, e) -> {
                if (action != EditorInfo.IME_ACTION_GO && action != EditorInfo.IME_ACTION_DONE) return false;
                open.performClick();
                return true;
            });
            text.requestFocus();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    private void back() {
        if (video != null) leaveVideo();
        else if (menu || scrolling) setMenu(false);
        else if (web.canGoBack()) web.goBack();
        else finish();
    }

    // API 26–32 still need the legacy Activity callback. API 33+ uses the dispatcher in onCreate.
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { back(); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean initial = down && e.getRepeatCount() == 0;
        if (k == KEYCODE_ESCAPE) {
            if (initial) back();
            return true;
        }
        if (k == KEYCODE_MENU) {
            if (initial && video == null) setMenu(!menu);
            return true;
        }
        if (k == KEYCODE_DPAD_CENTER || k == KEYCODE_ENTER || k == KEYCODE_NUMPAD_ENTER) {
            if (initial) {
                pointer.release();
                okHeld = true; longPress = false;
                bar.postDelayed(hold, 540);
            } else if (!down) {
                bar.removeCallbacks(hold);
                boolean click = okHeld && !longPress && !e.isCanceled();
                okHeld = false;
                if (click) {
                    if (menu) activate(selected);
                    else if (scrolling) setMenu(false);
                    else { hideNotice.run(); pointer.click(); }
                }
            }
            return true;
        }
        if (k >= KEYCODE_DPAD_UP && k <= KEYCODE_DPAD_RIGHT) {
            if (!down) pointer.release();
            else if (menu) {
                if (k == KEYCODE_DPAD_DOWN) setMenu(false);
                if (k == KEYCODE_DPAD_LEFT) selected = Math.max(0, selected - 1);
                if (k == KEYCODE_DPAD_RIGHT) selected = Math.min(buttons.length - 1, selected + 1);
                renderBar();
            } else if (scrolling && (k == KEYCODE_DPAD_UP || k == KEYCODE_DPAD_DOWN)) {
                if (e.getRepeatCount() % 6 == 0) pointer.scroll(k == KEYCODE_DPAD_UP ? -1 : 1);
            } else pointer.move(e);
            return true;
        }
        if (k == KEYCODE_PAGE_DOWN || k == KEYCODE_PAGE_UP) {
            if (initial && !menu) pointer.scroll(k == KEYCODE_PAGE_UP ? -1 : 1);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        immersive();
    }
    @Override protected void onPause() {
        bar.removeCallbacks(hold);
        okHeld = false;
        pointer.stop();
        web.evaluateJavascript("document.querySelectorAll('video,audio').forEach(m=>m.pause())", null);
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }
    @Override protected void onDestroy() {
        leaveVideo();
        stage.removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
