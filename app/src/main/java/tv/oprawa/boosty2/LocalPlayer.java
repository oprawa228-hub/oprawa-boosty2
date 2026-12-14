package tv.oprawa.boosty2;

import android.app.Activity;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.KeyEvent.*;
import static android.view.ViewGroup.LayoutParams.*;

/** Plays a completed Android download through a local, seekable file descriptor only. */
final class LocalPlayer {
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private static final AudioAttributes MOVIE = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
    private final Activity activity;
    private final FrameLayout stage;
    private final PlayerHud hud;
    private final Runnable closed;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private FrameLayout layer;
    private MediaPlayer player;
    private boolean ready, attached, requested, playing, focused;
    private int duration, pendingSeek;

    LocalPlayer(Activity activity, FrameLayout stage, PlayerHud hud, Runnable closed) {
        this.activity = activity;
        this.stage = stage;
        this.hud = hud;
        this.closed = closed;
        audio = activity.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(MOVIE)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) pause(); }, ui).build();
    }

    boolean visible() { return layer != null; }

    private static boolean isDownload(Uri uri) {
        return uri != null && "content".equals(uri.getScheme())
                && "downloads".equals(uri.getEncodedAuthority())
                && uri.getEncodedQuery() == null && uri.getEncodedFragment() == null
                && uri.getEncodedPath() != null
                && uri.getEncodedPath().matches("/(?:all_downloads|my_downloads|public_downloads|download)/[1-9][0-9]{0,18}");
    }

    void open(Uri uri) {
        if (visible() || activity.isFinishing() || activity.isDestroyed()) return;
        layer = new FrameLayout(activity);
        layer.setBackgroundColor(Color.BLACK);
        layer.setOnClickListener(v -> command("toggle"));
        hud.hide();
        hud.setTag(Boolean.TRUE);
        if (!isDownload(uri)) { fail(); return; }
        duration = 0;
        pendingSeek = -1;
        ready = attached = playing = false;
        requested = true;
        try {
            final MediaPlayer source = new MediaPlayer();
            player = source;
            source.setAudioAttributes(MOVIE);
            SurfaceView screen = new SurfaceView(activity);
            ProgressBar spinner = new ProgressBar(activity);
            screen.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder holder) {
                    if (source != player) return;
                    try {
                        source.setDisplay(holder);
                        source.setScreenOnWhilePlaying(true);
                        attached = true;
                        if (ready) startIfReady();
                    } catch (RuntimeException error) { fail(); }
                }
                @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int height) {}
                @Override public void surfaceDestroyed(SurfaceHolder holder) {
                    if (source != player) return;
                    attached = false;
                    pause();
                    if (source == player) {
                        try { source.setDisplay(null); }
                        catch (RuntimeException error) { fail(); }
                    }
                }
            });
            source.setOnVideoSizeChangedListener((mp, w, h) -> {
                if (mp == player) fit(screen, w, h);
            });
            source.setOnPreparedListener(mp -> {
                if (mp != player) return;
                try {
                    ready = true;
                    duration = Math.max(0, mp.getDuration());
                    fit(screen, mp.getVideoWidth(), mp.getVideoHeight());
                    spinner.setVisibility(View.GONE);
                    startIfReady();
                } catch (RuntimeException error) { fail(); }
            });
            source.setOnSeekCompleteListener(mp -> { if (mp == player) pendingSeek = -1; });
            source.setOnCompletionListener(mp -> { if (mp == player) close(); });
            source.setOnErrorListener((mp, what, extra) -> {
                if (mp == player) fail();
                return true;
            });
            layer.addView(screen, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER));
            layer.addView(spinner, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
            layer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (source == player && ready && (r - l != or - ol || b - t != ob - ot))
                    fit(screen, source.getVideoWidth(), source.getVideoHeight());
            });
            stage.addView(layer, stage.indexOfChild(hud), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            FILES.execute(() -> readLocal(source, uri));
        } catch (RuntimeException error) { fail(); }
    }

    private void readLocal(MediaPlayer source, Uri uri) {
        try {
            ParcelFileDescriptor file = activity.getContentResolver().openFileDescriptor(uri, "r");
            if (!ui.post(() -> prepare(source, file)) && file != null) file.close();
        } catch (IOException | RuntimeException error) {
            ui.post(() -> { if (source == player) fail(); });
        }
    }

    private void prepare(MediaPlayer source, ParcelFileDescriptor file) {
        // Never pass a URI to MediaPlayer. Even an obsolete request must close its descriptor.
        try (ParcelFileDescriptor fd = file) {
            if (source != player) return;
            if (fd == null || fd.getStatSize() <= 0) { fail(); return; }
            source.setDataSource(fd.getFileDescriptor());
            source.prepareAsync();
        } catch (IOException | RuntimeException error) {
            if (source == player) fail();
        }
    }

    private void fit(SurfaceView screen, int width, int height) {
        if (width <= 0 || height <= 0 || layer.getWidth() <= 0 || layer.getHeight() <= 0) return;
        float scale = Math.min((float) layer.getWidth() / width, (float) layer.getHeight() / height);
        int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
        if (screen.getLayoutParams().width != w || screen.getLayoutParams().height != h)
            screen.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }

    private void startIfReady() {
        if (!ready || !attached || !requested || playing) return;
        if (audio != null && audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            requested = false;
            Toast.makeText(activity, "Не удалось включить звук. Нажмите ОК для повтора.", Toast.LENGTH_SHORT).show();
            return;
        }
        focused = audio != null;
        player.start();
        playing = true;
    }

    private void command(String key) {
        if (player == null) return;
        if (!ready || !attached) {
            if ("pause".equals(key)) requested = false;
            if ("play".equals(key)) requested = true;
            return;
        }
        try {
            if ("toggle".equals(key) || "play".equals(key) || "pause".equals(key)) {
                if ("pause".equals(key) || ("toggle".equals(key) && playing)) pause();
                else { requested = true; startIfReady(); }
                if (player == null) return;
            }
            int position = pendingSeek >= 0 ? pendingSeek : Math.max(0, player.getCurrentPosition());
            if (duration > 0) position = Math.min(position, duration);
            if (duration > 0 && ("back".equals(key) || "forward".equals(key))) {
                long target = position + ("forward".equals(key) ? 10000L : -10000L);
                position = pendingSeek = (int) Math.max(0, Math.min(duration, target));
                player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
            }
            hud.show(key, "[" + position / 1000 + "," + duration / 1000 + "," + (playing ? 0 : 1)
                    + "," + Math.max(position, duration) / 1000 + "," + (pendingSeek >= 0 ? 1 : 0) + "]");
        } catch (RuntimeException error) { fail(); }
    }

    boolean handle(KeyEvent event) {
        if (!visible()) return false;
        String key = switch (event.getKeyCode()) {
            case KEYCODE_DPAD_CENTER, KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER, KEYCODE_SPACE,
                    KEYCODE_MEDIA_PLAY_PAUSE -> "toggle";
            case KEYCODE_MEDIA_PLAY -> "play";
            case KEYCODE_MEDIA_PAUSE -> "pause";
            case KEYCODE_DPAD_LEFT, KEYCODE_MEDIA_REWIND -> "back";
            case KEYCODE_DPAD_RIGHT, KEYCODE_MEDIA_FAST_FORWARD -> "forward";
            case KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> "info";
            case KEYCODE_ESCAPE, KEYCODE_MEDIA_STOP -> "exit";
            default -> null;
        };
        if (key == null) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int count = event.getRepeatCount();
            if ("exit".equals(key)) close();
            else if (count == 0 || (count % 5 == 0 && ("forward".equals(key) || "back".equals(key))))
                command(key);
        }
        return true;
    }

    void pause() {
        requested = false;
        if (!playing || player == null) return;
        try { player.pause(); }
        catch (RuntimeException error) { fail(); return; }
        playing = false;
        dropFocus();
    }

    private void dropFocus() {
        if (!focused) return;
        focused = false;
        try { audio.abandonAudioFocusRequest(focus); }
        catch (RuntimeException ignored) { /* A system audio restart must not prevent release. */ }
    }

    private void fail() {
        if (!visible()) return;
        if (!activity.isFinishing() && !activity.isDestroyed())
            Toast.makeText(activity, "Не удалось открыть видео из загрузок.", Toast.LENGTH_LONG).show();
        close();
    }

    void close() {
        if (!visible()) return;
        FrameLayout old = layer;
        MediaPlayer source = player;
        layer = null;
        player = null;
        requested = playing = attached = ready = false;
        hud.hide();
        hud.setTag(null);
        dropFocus();
        try {
            if (source != null) source.release();
        } finally {
            stage.removeView(old);
            closed.run();
        }
    }
}
