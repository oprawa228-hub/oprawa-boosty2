package tv.oprawa.boosty2;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.Log;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import static android.view.KeyEvent.*;
import static tv.oprawa.boosty2.PlaybackPolicy.*;

/** One foreground viewing session. No WebView cookies, playlist cache or URL logging. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class NativePlayer implements Player.Listener {
    interface Host {
        void exit(boolean website);
        void save(int seconds, int length);
        void immersive();
    }
    private final Activity activity;
    private final Host host;
    private final SharedPreferences prefs;
    private final PlaybackPolicy options;
    private final FrameLayout parent, layer;
    private final NativeHud hud;
    private final SurfaceView picture;
    private final ExoPlayer player;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private int quality,source,seekCount,direction,waits,previousDrops,previousRendered;
    private long pending=-1,previousCheck,positionBeforeError,hideAfter,lastSave,healthySince;
    private boolean closed,pausedByApp,metrics,firstFrame,held,pressed,retried,reduced,loaded,failed;
    private Dialog dialog;
    private final Runnable tick=this::tick, commit=this::commitSeek;
    private final Runnable longClick=()->{
        if(pressed){held=true;toggleStats();}
    };
    private static final OkHttpClient HTTP=new OkHttpClient.Builder()
            .connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS)
            .followSslRedirects(false)
            .dns(name->{
                if(!trustedHost(name))throw new UnknownHostException("Unsupported media host");
                return Dns.SYSTEM.lookup(name);
            })
            .addNetworkInterceptor(chain->{
                if(!trusted(chain.request().url().toString()))throw new IOException("Unsupported media address");
                return chain.proceed(chain.request());
            }).build();

    NativePlayer(Activity a, FrameLayout container, SharedPreferences prefs, PlaybackPolicy options,
                 String title, String ua, Host callback) {
        this.activity=a;this.prefs=prefs;this.options=options;host=callback;parent=container;
        Log.setLogLevel(Log.LOG_LEVEL_OFF);
        layer=new FrameLayout(a);
        layer.setBackgroundColor(Color.BLACK);
        picture=new SurfaceView(a);
        layer.addView(picture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        hud=new NativeHud(a);
        hud.title(title);
        layer.addView(hud,-1,-1);
        layer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol||b-t!=ob-ot)fit();
        });
        OkHttpDataSource.Factory http=new OkHttpDataSource.Factory(HTTP).setUserAgent(ua);
        player=new ExoPlayer.Builder(a)
                .setRenderersFactory(new DefaultRenderersFactory(a).setEnableDecoderFallback(true))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(16000,60000,1500,3500).build())
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true)
                .setHandleAudioBecomingNoisy(true).build();
        player.setVideoSurfaceView(picture);
        player.addListener(this);
        quality=prefs.getInt("nativeHeight",AUTO);
        if(quality<0||(!options.sources.containsKey(quality)&&!options.adaptive()))quality=AUTO;
    }

    void open(long startMs){
        parent.addView(layer,-1,-1);
        layer.setFocusable(true);layer.requestFocus();
        load(options.choose(quality,0),startMs,true);
        tick();
    }

    private void load(int next,long time,boolean play){
        if(closed)return;
        cancelSeek();
        source=next;failed=false;firstFrame=false;loaded=false;
        previousCheck=healthySince=0;
        positionBeforeError=Math.max(0,time);
        if(source==0){failure();return;}
        applyLimit();
        String mime=source==HLS?MimeTypes.APPLICATION_M3U8:source==DASH?MimeTypes.APPLICATION_MPD:MimeTypes.VIDEO_MP4;
        MediaItem media=new MediaItem.Builder().setUri(options.sources.get(source)).setMimeType(mime).build();
        player.setMediaItem(media,positionBeforeError);
        player.setPlayWhenReady(play&&!pausedByApp);
        player.prepare();
        reveal();
    }

    private void applyLimit(){
        int h=quality==AUTO?(reduced?480:720):quality;
        int w=h>=1080?1920:h>=720?1280:h>=480?854:(h*16+8)/9;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setMaxVideoSize(w,h).setMaxVideoFrameRate(60)
                .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264).build());
    }
    private void fit(){
        if(closed)return;
        VideoSize v=player.getVideoSize();
        int w=layer.getWidth(),h=layer.getHeight();
        if(v.height<=0||v.width<=0||w==0||h==0)return;
        float ratio=v.width*v.pixelWidthHeightRatio/v.height;
        int width=Math.min(w,Math.round(h*ratio)),height=Math.min(h,Math.round(w/ratio));
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)picture.getLayoutParams();
        if(lp.width!=width||lp.height!=height){lp.width=width;lp.height=height;picture.setLayoutParams(lp);}
    }

    @Override public void onVideoSizeChanged(VideoSize size){fit();}
    @Override public void onRenderedFirstFrame(){
        if(closed)return;
        firstFrame=true;reveal();
    }
    @Override public void onIsPlayingChanged(boolean active){
        if(closed)return;
        healthySince=active?SystemClock.elapsedRealtime():0;
        previousCheck=0;
        layer.setKeepScreenOn(active||player.getPlaybackState()==Player.STATE_BUFFERING);
        if(!active)save();
        reveal();
    }
    @Override public void onPlaybackStateChanged(int state){
        if(closed)return;
        if(state==Player.STATE_READY)loaded=true;
        if(state==Player.STATE_BUFFERING&&loaded&&player.getPlayWhenReady()&&!userSeek)waits++;
        if(state==Player.STATE_READY)userSeek=false;
        if(state==Player.STATE_ENDED){player.pause();save();}
        layer.setKeepScreenOn(player.isPlaying()||state==Player.STATE_BUFFERING);
        render();
    }

    @Override public void onPlayerError(PlaybackException error){
        if(closed)return;
        long pos=pending>=0?pending:Math.max(0,player.getCurrentPosition());
        if(pos>0)positionBeforeError=pos;
        int other=options.choose(quality,source);
        if(retried||pausedByApp){failure();return;}
        retried=true;
        boolean play=player.getPlayWhenReady();
        ui.post(()->{if(!closed)load(other==0?source:other,positionBeforeError,play);});
    }
    private void failure(){
        failed=true;
        layer.setKeepScreenOn(false);
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(pausedByApp||closed)return;
        menu("Видео не запустилось",java.util.Arrays.asList("Повторить","Открыть на сайте Boosty","К каталогу"),0,i->{
            if(i==0){retried=false;load(options.choose(quality,0),positionBeforeError,true);}
            else leave(i==1);
        });
    }
    private void reveal(){
        hideAfter=SystemClock.elapsedRealtime()+3500;
        render();
    }
    private void render(){
        if(closed)return;
        boolean buffering=!failed&&(!firstFrame||player.getPlaybackState()==Player.STATE_BUFFERING);
        boolean shown=failed||!player.isPlaying()||SystemClock.elapsedRealtime()<hideAfter||pending>=0;
        hud.controls(shown);
        VideoSize v=player.getVideoSize();
        String badge=(quality==0?"Авто":"Выбрано "+quality+"p");
        if(v.height>0)badge=(quality==0?"Авто   ·   ":"")+v.height+"p";
        if(player.getPlaybackParameters().speed!=1f)badge+="   "+player.getPlaybackParameters().speed+"×";
        hud.update(player.getCurrentPosition(),player.getDuration(),player.getBufferedPosition(),
                   player.getPlayWhenReady(),buffering,badge,pending);
        String state=failed?"Ошибка":pending>=0?"Перемотка":buffering?"Загрузка":player.isPlaying()?"Просмотр":"Пауза";
        String info="Media3 · "+state+" · "+badge;
        if(metrics)info+="\n"+diagnostics();
        if(!info.contentEquals(hud.getContentDescription()==null?"":hud.getContentDescription()))hud.setContentDescription(info);
    }
    private String diagnostics(){
        DecoderCounters counters=player.getVideoDecoderCounters();
        Format f=player.getVideoFormat();
        String rate=f!=null&&f.frameRate>0?"   ·   "+Math.round(f.frameRate)+" кадр/с":"";
        VideoSize v=player.getVideoSize();
        String label="Media3   ·   "+(source==HLS?"HLS":source==DASH?"DASH":"MP4");
        String format=v.width+"×"+v.height+rate;
        String frames="Кадры…";
        if(counters!=null){
            counters.ensureUpdated();
            int d=counters.droppedBufferCount,n=counters.renderedOutputBufferCount+d;
            frames="Пропуски   "+d+" / "+n+"   ·   "+String.format(Locale.ROOT,"%.1f",d*100.0/Math.max(1,n))+"%";
        }
        String report=label+"\n"+format+"\nЗапас   "+player.getTotalBufferedDuration()/1000+" с   ·   Ожидания   "+waits+
                "\n"+frames+"\nПозиция   "+player.getCurrentPosition()/1000+" с";
        hud.stats(report);
        return report;
    }
    private void tick(){
        if(closed||pausedByApp)return;
        long now=SystemClock.elapsedRealtime();
        if(player.isPlaying()){
            if(now-lastSave>=15000){lastSave=now;save();}
            if(healthySince>0&&now-healthySince>=30000)retried=false;
            checkDrops(now);
        }
        render();
        ui.postDelayed(tick,pending>=0||now<hideAfter?350:1000);
    }
    private void checkDrops(long now){
        if(quality!=AUTO||reduced||player.getVideoSize().height<=480||!firstFrame)return;
        DecoderCounters d=player.getVideoDecoderCounters();
        if(d==null)return;
        d.ensureUpdated();
        int shown=d.renderedOutputBufferCount,missed=d.droppedBufferCount;
        if(previousCheck!=0&&now-previousCheck<6500)return;
        if(previousCheck!=0&&shouldReduce(now-previousCheck,shown-previousRendered,missed-previousDrops)){
            reduced=true;
            if(source<0)applyLimit();
            else if(options.sources.containsKey(480))load(480,player.getCurrentPosition(),true);
            reveal();
        }
        previousCheck=now;previousRendered=shown;previousDrops=missed;
    }

    private void save(){
        if(closed||!firstFrame||!loaded||player.getDuration()<=0)return;
        long pos=player.getCurrentPosition();
        if(pos>=1000)host.save((int)(pos/1000),(int)(player.getDuration()/1000));
    }
    private void toggleStats(){
        metrics=!metrics;
        if(!metrics)hud.stats("");
        render();
    }
    private void cancelSeek(){
        ui.removeCallbacks(commit);
        pending=-1;seekCount=direction=0;
    }
    private void move(int dir){
        if(player.getDuration()<=0||!player.isCurrentMediaItemSeekable()){reveal();return;}
        if(direction!=dir){direction=dir;seekCount=0;}
        pending=target(pending>=0?pending:player.getCurrentPosition(),player.getDuration(),dir,seekCount++);
        ui.removeCallbacks(commit);ui.postDelayed(commit,570);
        reveal();
    }
    private boolean userSeek;
    private void commitSeek(){
        if(pending<0||closed)return;
        long to=pending;cancelSeek();
        userSeek=true;player.seekTo(to);
        if(player.getPlaybackState()==Player.STATE_READY)userSeek=false;
        previousCheck=0;reveal();
    }
    private void toggle(){
        if(failed){failure();return;}
        if(pending>=0){commitSeek();return;}
        if(player.getPlaybackState()==Player.STATE_ENDED){player.seekTo(0);player.play();}
        else if(player.getPlayWhenReady())player.pause();
        else player.play();
        reveal();
    }
    private void menu(String title,List<String> items,int current,IntConsumer select){
        if(dialog!=null||closed||activity.isFinishing())return;
        Dialog d=PlayerMenu.create(activity,title,items,current,index->{
            if(!closed)select.accept(index);
        });
        dialog=d;
        d.setOnDismissListener(x->{
            if(dialog==d)dialog=null;
            if(!closed){host.immersive();reveal();}
        });
        d.setOnCancelListener(x->{if(failed)leave(false);});
        d.show();
    }
    private void qualities(){
        List<Integer> levels=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        levels.add(AUTO);labels.add("Авто    ·    до 720p");
        for(int h:options.sources.descendingKeySet())if(h>0){
            levels.add(h);labels.add(h+"p"+(h==480?"    ·    Меньше нагрузка":""));
        }
        if(levels.size()==1&&options.adaptive()){
            for(int h:new int[]{1080,720,480,360}){
                levels.add(h);labels.add("До "+h+"p");
            }
        }
        menu("Качество видео",labels,Math.max(0,levels.indexOf(quality)),index->{
            int h=levels.get(index);
            prefs.edit().putInt("nativeHeight",h).apply();
            quality=h;reduced=false;retried=false;
            int next=options.choose(h,0);
            if(next==source){applyLimit();previousCheck=0;reveal();}
            else load(next,player.getCurrentPosition(),player.getPlayWhenReady());
        });
    }
    private void settings(){
        List<String> items=java.util.Arrays.asList("Качество видео","Скорость воспроизведения",
            "Смотреть с начала",metrics?"Скрыть статистику":"Статистика видео","Открыть на сайте Boosty");
        menu("Параметры просмотра",items,0,i->{
            if(i==0)ui.post(this::qualities);
            if(i==1)ui.post(this::speed);
            if(i==2){player.seekTo(0);player.play();reveal();}
            if(i==3)toggleStats();
            if(i==4)leave(true);
        });
    }
    private void speed(){
        float[] rates={0.75f,1f,1.25f,1.5f,1.75f,2f};
        int selected=1;
        List<String> choices=new ArrayList<>();
        for(int k=0;k<rates.length;k++){
            if(player.getPlaybackParameters().speed==rates[k])selected=k;
            choices.add(rates[k]==1?"Обычная":Float.toString(rates[k]).replace('.',',')+"×");
        }
        menu("Скорость воспроизведения",choices,selected,i->{player.setPlaybackSpeed(rates[i]);reveal();});
    }
    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN,initial=down&&e.getRepeatCount()==0;
        switch(k){
            case KEYCODE_ESCAPE:if(initial)back();return true;
            case KEYCODE_DPAD_CENTER:case KEYCODE_ENTER:case KEYCODE_NUMPAD_ENTER:
                if(initial){held=false;pressed=true;ui.postDelayed(longClick,540);}
                else if(!down){
                    ui.removeCallbacks(longClick);
                    boolean click=pressed&&!held&&!e.isCanceled();
                    pressed=false;
                    if(click)toggle();
                }
                return true;
            case KEYCODE_DPAD_LEFT:case KEYCODE_MEDIA_REWIND:
            case KEYCODE_DPAD_RIGHT:case KEYCODE_MEDIA_FAST_FORWARD:
                if(down&&e.getRepeatCount()%3==0)
                    move((k==KEYCODE_DPAD_LEFT||k==KEYCODE_MEDIA_REWIND)?-1:1);
                return true;
            case KEYCODE_DPAD_UP:if(initial){cancelSeek();qualities();}return true;
            case KEYCODE_DPAD_DOWN:case KEYCODE_MENU:if(initial){cancelSeek();settings();}return true;
            case KEYCODE_MEDIA_PLAY_PAUSE:if(initial)toggle();return true;
            case KEYCODE_MEDIA_PAUSE:if(initial)player.pause();return true;
            case KEYCODE_MEDIA_PLAY:if(initial)player.play();return true;
            case KEYCODE_MEDIA_STOP:if(initial)leave(false);return true;
            default:return false;
        }
    }
    void back(){
        if(pending>=0){cancelSeek();reveal();}
        else if(metrics)toggleStats();
        else leave(false);
    }
    void pause(){
        if(closed)return;
        pausedByApp=true;pressed=false;
        cancelSeek();ui.removeCallbacks(longClick);ui.removeCallbacks(tick);
        save();player.pause();
    }
    void resume(){
        if(closed||!pausedByApp)return;
        pausedByApp=false;
        if(failed&&dialog==null)failure();
        tick();
    }
    private void leave(boolean website){
        if(closed)return;
        close();
        host.exit(website);
    }
    void close(){
        if(closed)return;
        save();closed=true;
        ui.removeCallbacksAndMessages(null);
        if(dialog!=null)dialog.dismiss();
        player.removeListener(this);
        player.release();
        options.sources.clear();
        parent.removeView(layer);
    }
}
