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
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.Log;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.TreeSet;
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
        boolean favorite();
        boolean toggleFavorite();
        void author();
    }
    private final Activity activity;
    private final Host host;
    private final SharedPreferences prefs;
    private final PlaybackPolicy options;
    private final boolean live;
    private final FrameLayout parent, layer;
    private final NativeHud hud;
    private final SurfaceView picture;
    private final ExoPlayer player;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private int quality,source,direction,waits,observedHeight,loadId;
    private long heldSince,positionBeforeError,lastSave,healthySince;
    private final DropWindow drops=new DropWindow();
    private final TreeSet<Integer> knownHeights=new TreeSet<>();
    private final PlayerControls controls;
    private boolean night,starred,lastShown;
    private int lastState=-1,lastHeight=-1,lastQuality=-1;
    private boolean closed,pausedByApp,metrics,firstFrame,held,pressed,retried,loaded,failed,playOnRetry;
    private Dialog dialog;
    private final Runnable tick=this::tick, repeat=this::repeatStep;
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
                 String title, String author, android.graphics.Bitmap avatar, String ua, Host callback) {
        this(a,container,prefs,options,title,author,avatar,ua,callback,false);
    }

    NativePlayer(Activity a, FrameLayout container, SharedPreferences prefs, PlaybackPolicy options,
                 String title, String author, android.graphics.Bitmap avatar, String ua, Host callback, boolean live) {
        this.activity=a;this.prefs=prefs;this.options=options;host=callback;parent=container;
        this.live=live;
        controls=new PlayerControls(live);
        Log.setLogLevel(Log.LOG_LEVEL_OFF);
        layer=new FrameLayout(a);
        layer.setBackgroundColor(Color.BLACK);
        picture=new SurfaceView(a);
        layer.addView(picture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        hud=new NativeHud(a);
        hud.title(title,author,avatar);
        starred=!live&&host.favorite();
        layer.getViewTreeObserver().addOnWindowFocusChangeListener(focused->{
            if(!focused){
                stopRepeat();pressed=false;ui.removeCallbacks(longClick);
            }
        });
        layer.addView(hud,-1,-1);
        layer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol||b-t!=ob-ot)fit();
        });
        String appAgent=ua==null||ua.trim().isEmpty()?"OprawaBoosty/2.0 (Android TV)":ua;
        OkHttpDataSource.Factory http=new OkHttpDataSource.Factory(HTTP).setUserAgent(appAgent);
        DefaultRenderersFactory renderers=new DefaultRenderersFactory(a).setEnableDecoderFallback(true);
        if(live)renderers.setMediaCodecSelector(NativePlayer::liveDecoders);
        player=new ExoPlayer.Builder(a)
                .setRenderersFactory(renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(16000,60000,1500,3500).build())
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true)
                .setHandleAudioBecomingNoisy(true).build();
        player.setVideoSurfaceView(picture);
        player.addListener(this);
        quality=live?AUTO:prefs.getInt("nativeHeight",AUTO);
        if(quality<0||(!options.sources.containsKey(quality)&&!options.adaptive()))quality=AUTO;
    }

    // Goldfish reports adaptive H.264 but keeps its first output size across resolution
    // changes. Reconfigure that codec on a size change. Leave hardware TV decoders alone.
    private static List<MediaCodecInfo> liveDecoders(String mime,boolean secure,boolean tunneling)
            throws androidx.media3.exoplayer.mediacodec.MediaCodecUtil.DecoderQueryException {
        List<MediaCodecInfo> codecs=MediaCodecSelector.DEFAULT.getDecoderInfos(mime,secure,tunneling);
        if(!MimeTypes.VIDEO_H264.equals(mime))return codecs;
        List<MediaCodecInfo> result=new ArrayList<>(codecs);
        for(int i=0;i<result.size();i++){
            MediaCodecInfo c=result.get(i);
            if(c.adaptive&&"c2.goldfish.h264.decoder".equals(c.name))
                result.set(i,MediaCodecInfo.newInstance(c.name,c.mimeType,c.codecMimeType,c.capabilities,
                        c.hardwareAccelerated,c.softwareOnly,c.vendor,true,c.secure));
        }
        return result;
    }

    void open(long startMs){
        parent.addView(layer,-1,-1);
        layer.setFocusable(true);layer.requestFocus();
        load(options.choose(quality,0),startMs,true);
        tick();
    }

    private void load(int next,long time,boolean play){
        if(closed)return;
        discardSeek();userSeek=false;
        ++loadId;
        source=next;failed=false;firstFrame=false;loaded=false;playOnRetry=play;
        drops.reset();healthySince=0;observedHeight=0;
        positionBeforeError=live?0:Math.max(0,time);
        if(source==0||(live&&source!=HLS&&source!=DASH)){failure();return;}
        // Overrides belong to the previous manifest, including after HLS/DASH failover.
        if(live)quality=AUTO;
        applyLimit();
        String mime=source==HLS?MimeTypes.APPLICATION_M3U8:source==DASH?MimeTypes.APPLICATION_MPD:MimeTypes.VIDEO_MP4;
        MediaItem media=new MediaItem.Builder().setUri(options.sources.get(source)).setMimeType(mime).build();
        // The manifest owns the live edge. Position 0 would start at the oldest DVR segment.
        if(live)player.setMediaItem(media);
        else player.setMediaItem(media,positionBeforeError);
        player.setPlayWhenReady(play&&!pausedByApp);
        player.prepare();
        reveal();
    }

    private void applyLimit(){
        int h=options.limit(quality);
        int w=h>=1080?1920:h>=720?1280:h>=480?854:(h*16+8)/9;
        var params=player.getTrackSelectionParameters().buildUpon()
                .setMaxVideoSize(w,h).setMaxVideoFrameRate(60)
                .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264);
        if(live)params.clearOverridesOfType(C.TRACK_TYPE_VIDEO);
        player.setTrackSelectionParameters(params.build());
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

    @Override public void onVideoSizeChanged(VideoSize size){
        if(size.height>0&&observedHeight!=size.height){
            observedHeight=size.height;
            drops.reset();
        }
        fit();
    }
    @Override public void onRenderedFirstFrame(){
        if(closed)return;
        if(!firstFrame){firstFrame=true;reveal();}
    }
    @Override public void onIsPlayingChanged(boolean active){
        if(closed)return;
        healthySince=active?SystemClock.elapsedRealtime():0;
        drops.reset();
        layer.setKeepScreenOn(active||player.getPlaybackState()==Player.STATE_BUFFERING);
        if(!active)save();
        if(active&&controls.visible())reveal();else render();
    }
    @Override public void onPlaybackStateChanged(int state){
        if(closed)return;
        if(live&&state==Player.STATE_ENDED){failure();return;}
        if(state==Player.STATE_READY)loaded=true;
        if(state==Player.STATE_BUFFERING&&loaded&&player.getPlayWhenReady()&&!userSeek)waits++;
        if(state==Player.STATE_READY)userSeek=false;
        if(state==Player.STATE_ENDED){player.pause();save();reveal();}
        layer.setKeepScreenOn(player.isPlaying()||state==Player.STATE_BUFFERING);
        render();
    }

    @Override public void onPlayerError(PlaybackException error){
        if(closed)return;
        if(!live){
            long pos=Math.max(0,player.getCurrentPosition());
            if(pos>0)positionBeforeError=pos;
        }
        playOnRetry=!pausedByApp&&(controls.seeking()?controls.resumePlayback():player.getPlayWhenReady());
        if(retried||pausedByApp){failure();return;}
        int other=live?retryLiveSource():options.retry(quality,source,observedHeight);
        int failedLoad=loadId;
        retried=true;
        ui.post(()->{if(!closed&&failedLoad==loadId)load(other,positionBeforeError,playOnRetry);});
    }
    private int retryLiveSource(){
        int other=options.choose(AUTO,source);
        return other==HLS||other==DASH?other:source;
    }
    private void failure(){
        discardSeek();failed=true;
        layer.setKeepScreenOn(false);
        if(dialog!=null){dialog.dismiss();dialog=null;}
        if(pausedByApp||closed)return;
        String title=live?(player.getPlaybackState()==Player.STATE_ENDED?"Эфир завершён":"Эфир недоступен"):"Видео не запустилось";
        menu(title,java.util.Arrays.asList(live?"Подключиться снова":"Повторить","Открыть на сайте Boosty","К каталогу"),-1,i->{
            if(i==0){retried=false;load(options.choose(quality,0),positionBeforeError,live||playOnRetry);}
            else leave(i==1);
        });
    }
    private void reveal(){
        controls.show(SystemClock.elapsedRealtime());
        render();
    }

    private String focusedLabel(){
        return switch(controls.focus()){
            case PLAY -> player.getPlayWhenReady()?"Пауза":live?"Вернуться в эфир":"Смотреть";
            case QUALITY -> "Качество видео";
            case SPEED -> "Скорость воспроизведения";
            case SETTINGS -> "Параметры просмотра";
            case INFO -> metrics?"Скрыть статистику":live?"Статистика эфира":"Статистика видео";
            case AUTHOR -> "Открыть автора";
            case NIGHT -> night?"Выключить ночной режим":"Ночной режим";
            case FAVORITE -> starred?"Убрать из избранного":"В избранное";
        };
    }

    private void render(){
        if(closed)return;
        boolean free=dialog==null&&!pausedByApp&&!failed;
        boolean seeking=controls.seeking();
        boolean buffering=!failed&&(!firstFrame||player.getPlaybackState()==Player.STATE_BUFFERING);
        controls.expire(SystemClock.elapsedRealtime(),player.isPlaying(),!free||pressed);
        boolean shown=free&&(controls.visible()||seeking);
        hud.controls(shown,night);
        hud.buffering(free&&buffering&&!seeking);
        if(shown){
            if(live)hud.updateLive(player.getPlayWhenReady(),controls,qualityLabel(quality),metrics);
            else hud.update(player.getCurrentPosition(),player.getDuration(),player.getBufferedPosition(),
                    player.getPlayWhenReady(),qualityLabel(quality),player.getPlaybackParameters().speed,
                    controls,starred,metrics);
        }
        // Keep the clean frame free of timeline layout, formatting and paint work.
        int height=player.getVideoSize().height;
        int state=failed?0:seeking?1:buffering?2:player.isPlaying()?3:4;
        if(!shown&&!metrics&&!lastShown&&lastState==state&&lastHeight==height&&lastQuality==quality)return;
        lastState=state;lastHeight=height;lastQuality=quality;lastShown=shown||metrics;
        String badge=quality==AUTO?"Авто":"Выбрано "+quality+"p";
        if(height>0)badge=(quality==AUTO?"Авто   ·   ":"")+height+"p";
        if(!live&&player.getPlaybackParameters().speed!=1f)badge+="   "+player.getPlaybackParameters().speed+"×";
        String info="Media3 · "+(failed?"Ошибка":seeking?"Перемотка":buffering?"Загрузка":player.isPlaying()?(live?"В эфире":"Просмотр"):"Пауза")+" · "+badge;
        if(shown)info+=seeking?"\nШкала   "+controls.target()/1000+" с":"\nФокус   "+focusedLabel();
        if(metrics&&free&&!seeking)info+="\n"+diagnostics();
        else hud.stats("");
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
        String timing;
        if(live){
            long delay=player.getCurrentLiveOffset();
            timing=delay>=0?"Задержка эфира   "+delay/1000+" с":"Прямой эфир";
        }else timing="Позиция   "+player.getCurrentPosition()/1000+" с";
        String report=label+"\n"+format+"\nЗапас   "+player.getTotalBufferedDuration()/1000+" с   ·   Ожидания   "+waits+
                "\n"+frames+"\n"+timing;
        hud.stats(report);
        return report;
    }
    private void tick(){
        if(closed||pausedByApp)return;
        long now=SystemClock.elapsedRealtime();
        if(player.isPlaying()){
            if(!live){
                if(firstFrame)positionBeforeError=Math.max(0,player.getCurrentPosition());
                if(now-lastSave>=15000){lastSave=now;save();}
            }
            if(healthySince>0&&now-healthySince>=30000)retried=false;
            if(!live)checkDrops(now);
        }
        render();
        ui.postDelayed(tick,controls.visible()&&dialog==null&&player.isPlaying()?350:1000);
    }
    // Enumerate only video renditions the renderer actually supports. Refresh this
    // on demand, leaving the normal playback tick free of track enumeration.
    private List<Integer> videoHeights(){
        List<Integer> heights=new ArrayList<>();
        if(source<0)for(Tracks.Group group:player.getCurrentTracks().getGroups()){
            if(group.getType()!=C.TRACK_TYPE_VIDEO)continue;
            for(int i=0;i<group.length;i++){
                int height=group.getTrackFormat(i).height;
                if(height>0&&group.isTrackSupported(i))heights.add(height);
            }
        }
        knownHeights.addAll(heights);
        return heights;
    }
    private void checkDrops(long now){
        int height=player.getVideoSize().height;
        if(quality!=AUTO||height<=480||height>options.limit(AUTO)||!firstFrame||dialog!=null){
            drops.reset();
            return;
        }
        if(!drops.due(now))return;
        DecoderCounters d=player.getVideoDecoderCounters();
        if(d==null)return;
        d.ensureUpdated();
        if(!drops.sample(now,d.renderedOutputBufferCount,d.droppedBufferCount))return;
        int next=options.reduce(quality,source,height,videoHeights());
        if(next==0)return;
        drops.reset();
        if(next==source)applyLimit();
        else load(next,player.getCurrentPosition(),player.getPlayWhenReady());
    }

    private void save(){
        if(live||closed||!firstFrame||!loaded||player.getDuration()<=0)return;
        long pos=player.getCurrentPosition();
        if(pos>=1000)host.save((int)(pos/1000),(int)(player.getDuration()/1000));
    }
    private void toggleStats(){
        metrics=!metrics;
        if(!metrics)hud.stats("");
        render();
    }
    private boolean userSeek;
    private void stopRepeat(){
        ui.removeCallbacks(repeat);
        direction=0;
    }
    private void discardSeek(){
        stopRepeat();
        controls.finish(false,false,SystemClock.elapsedRealtime());
    }
    private boolean beginSeek(){
        if(controls.seeking())return true;
        if(live||!player.isCurrentMediaItemSeekable()||
                !controls.begin(player.getCurrentPosition(),player.getDuration(),player.getPlayWhenReady())){
            reveal();return false;
        }
        player.pause();
        return true;
    }
    private void startArrow(int dir){
        stopRepeat();
        if(controls.visible()){
            controls.move(dir,SystemClock.elapsedRealtime());
        }else if(beginSeek()){
            direction=dir;
            heldSince=SystemClock.uptimeMillis();
            controls.step(dir,0);
            ui.postDelayed(repeat,420);
        }
        render();
    }
    private void repeatStep(){
        if(closed||pausedByApp||dialog!=null||!controls.seeking()||direction==0||!activity.hasWindowFocus()){
            stopRepeat();return;
        }
        controls.step(direction,SystemClock.uptimeMillis()-heldSince);
        render();
        ui.postDelayed(repeat,175);
    }
    private void seek(long to){
        if(live)return;
        userSeek=true;drops.reset();positionBeforeError=Math.max(0,to);
        player.seekTo(to);
        if(player.getPlaybackState()==Player.STATE_READY)userSeek=false;
    }
    private void finishSeek(boolean apply,boolean toBar){
        if(!controls.seeking())return;
        stopRepeat();
        boolean resume=controls.resumePlayback();
        long to=controls.finish(apply,toBar,SystemClock.elapsedRealtime());
        if(to>=0)seek(to);
        if(resume&&!pausedByApp)player.play();
        render();
    }
    private void play(boolean active){
        if(failed){failure();return;}
        controls.show(SystemClock.elapsedRealtime());
        if(active){
            if(live){
                // Pauses, including background pauses, may outlast the sliding playlist.
                if(!player.getPlayWhenReady())player.seekToDefaultPosition();
            }else if(player.getPlaybackState()==Player.STATE_ENDED)seek(0);
            player.play();
        }else player.pause();
        render();
    }
    private void click(){
        if(failed){failure();return;}
        if(controls.seeking()){finishSeek(true,false);return;}
        if(!controls.visible()){reveal();return;}
        controls.show(SystemClock.elapsedRealtime());
        switch(controls.focus()){
            case PLAY -> play(!player.getPlayWhenReady());
            case INFO -> toggleStats();
            case FAVORITE -> {starred=host.toggleFavorite();render();}
            case AUTHOR -> {close();host.author();}
            case NIGHT -> {night=!night;render();}
            case QUALITY -> qualities();
            case SPEED -> speed();
            case SETTINGS -> settings();
        }
    }
    private void menu(String title,List<String> items,int current,IntConsumer select){
        if(dialog!=null||closed||activity.isFinishing())return;
        Dialog d=PlayerMenu.create(activity,title,items,current,index->{
            if(!closed)select.accept(index);
        });
        dialog=d;render();
        d.setOnDismissListener(x->{
            if(dialog==d)dialog=null;
            if(!closed){host.immersive();reveal();}
        });
        d.setOnCancelListener(x->{if(failed)leave(false);});
        d.show();
    }
    // Only the active manifest can tell us which live variants actually exist.
    // Prefer the current video group when multiple codecs have the same height.
    private TreeMap<Integer,TrackSelectionOverride> liveVariants(Tracks tracks){
        TreeMap<Integer,TrackSelectionOverride> variants=new TreeMap<>();
        for(Tracks.Group group:tracks.getGroups()){
            if(group.getType()!=C.TRACK_TYPE_VIDEO)continue;
            for(int i=0;i<group.length;i++){
                int h=group.getTrackFormat(i).height;
                if(h<=0||!group.isTrackSupported(i))continue;
                if(group.isSelected()||!variants.containsKey(h))
                    variants.put(h,new TrackSelectionOverride(group.getMediaTrackGroup(),i));
            }
        }
        return variants;
    }
    private void selectLiveQuality(int height,Tracks tracks){
        if(closed||failed)return;
        TrackSelectionOverride choice=height==AUTO?null:liveVariants(tracks).get(height);
        quality=choice==null?AUTO:height;
        if(choice==null)applyLimit();
        else player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(choice).build());
        render();
    }
    @Override public void onTracksChanged(Tracks tracks){
        if(!live||closed||failed||quality==AUTO||tracks.isEmpty())return;
        // A new period can replace the group even while keeping the same heights.
        for(Tracks.Group group:tracks.getGroups()){
            if(group.getType()==C.TRACK_TYPE_VIDEO&&group.isSelected()&&
                    player.getTrackSelectionParameters().overrides.containsKey(group.getMediaTrackGroup()))return;
        }
        if(tracks.isTypeSelected(C.TRACK_TYPE_VIDEO))selectLiveQuality(quality,tracks);
    }
    private void liveQualities(){
        List<Integer> levels=new ArrayList<>();
        levels.add(AUTO);
        levels.addAll(liveVariants(player.getCurrentTracks()).descendingKeySet());
        List<String> labels=new ArrayList<>();
        for(int h:levels)labels.add(qualityLabel(h));
        menu("Качество видео",labels,Math.max(0,levels.indexOf(quality)),index->{
            // Resolve again after the dialog; the playlist may have changed.
            selectLiveQuality(levels.get(index),player.getCurrentTracks());
        });
    }
    private void qualities(){
        if(live){liveQualities();return;}
        videoHeights();
        List<Integer> levels=options.levels(knownHeights);
        List<String> labels=new ArrayList<>();
        for(int h:levels)labels.add(qualityLabel(h));
        menu("Качество видео",labels,Math.max(0,levels.indexOf(quality)),index->{
            int h=levels.get(index);
            prefs.edit().putInt("nativeHeight",h).apply();
            quality=h;drops.reset();retried=false;
            int next=options.choose(h,0);
            if(next==source){applyLimit();reveal();}
            else load(next,player.getCurrentPosition(),player.getPlayWhenReady());
        });
    }
    private void settings(){
        if(live){
            menu("Прямой эфир",java.util.Arrays.asList("Качество видео","Вернуться в эфир",
                    metrics?"Скрыть статистику":"Статистика эфира","Открыть на сайте Boosty","К каталогу"),-1,i->{
                if(i==0)ui.post(this::qualities);
                if(i==1){player.seekToDefaultPosition();player.play();reveal();}
                if(i==2)toggleStats();
                if(i>=3)leave(i==3);
            });
            return;
        }
        List<String> items=java.util.Arrays.asList("Качество видео","Скорость воспроизведения",
            "Смотреть с начала",metrics?"Скрыть статистику":"Статистика видео","Открыть на сайте Boosty");
        menu("Параметры просмотра",items,-1,i->{
            if(i==0)ui.post(this::qualities);
            if(i==1)ui.post(this::speed);
            if(i==2){seek(0);play(true);}
            if(i==3)toggleStats();
            if(i==4)leave(true);
        });
    }
    private void speed(){
        float[] rates={0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f};
        int selected=2;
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
                if(initial){
                    stopRepeat();
                    held=false;pressed=true;
                    if(!controls.seeking())ui.postDelayed(longClick,540);
                }else if(!down){
                    ui.removeCallbacks(longClick);
                    boolean click=pressed&&!held&&!e.isCanceled();
                    pressed=false;
                    if(click)click();
                }
                return true;
            case KEYCODE_DPAD_LEFT:case KEYCODE_DPAD_RIGHT:
                int dir=k==KEYCODE_DPAD_LEFT?-1:1;
                if(initial)startArrow(dir);
                else if(!down&&dir==direction)stopRepeat();
                return true;
            case KEYCODE_DPAD_UP:
                if(initial){stopRepeat();beginSeek();render();}
                return true;
            case KEYCODE_DPAD_DOWN:
                if(initial){
                    if(controls.seeking())finishSeek(false,true);
                    else if(controls.visible()){controls.hide();render();}
                    else reveal();
                }
                return true;
            case KEYCODE_MENU:
                if(initial){finishSeek(false,false);settings();}
                return true;
            case KEYCODE_MEDIA_FAST_FORWARD:case KEYCODE_MEDIA_REWIND:
                if(initial&&!live&&player.isCurrentMediaItemSeekable()&&player.getDuration()>1000){
                    finishSeek(false,false);
                    seek(target(player.getCurrentPosition(),player.getDuration(),k==KEYCODE_MEDIA_REWIND?-1:1,0));
                    reveal();
                }
                return true;
            case KEYCODE_MEDIA_PLAY_PAUSE:case KEYCODE_MEDIA_PLAY:case KEYCODE_MEDIA_PAUSE:
                if(initial){
                    boolean playing=controls.seeking()?controls.resumePlayback():player.getPlayWhenReady();
                    discardSeek();
                    play(k==KEYCODE_MEDIA_PLAY||k==KEYCODE_MEDIA_PLAY_PAUSE&&!playing);
                }
                return true;
            case KEYCODE_MEDIA_STOP:if(initial)leave(false);return true;
            default:return false;
        }
    }
    void back(){
        if(controls.seeking())finishSeek(false,false);
        else if(metrics)toggleStats();
        else if(controls.visible()){controls.hide();render();}
        else leave(false);
    }
    void pause(){
        if(closed)return;
        pausedByApp=true;pressed=false;
        discardSeek();ui.removeCallbacks(longClick);ui.removeCallbacks(tick);
        save();player.pause();
    }
    void resume(){
        if(closed||!pausedByApp)return;
        pausedByApp=false;
        if(failed&&dialog==null)failure();
        reveal();tick();
    }
    private void leave(boolean website){
        if(closed)return;
        close();
        host.exit(website);
    }
    void close(){
        if(closed)return;
        discardSeek();save();closed=true;
        ui.removeCallbacksAndMessages(null);
        if(dialog!=null)dialog.dismiss();
        player.removeListener(this);
        player.release();
        options.sources.clear();
        parent.removeView(layer);
    }
}
