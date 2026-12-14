package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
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
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static android.view.KeyEvent.*;
import static android.view.ViewGroup.LayoutParams.*;
import static tv.oprawa.boosty2.TvRail.*;

public final class BrowserActivity extends Activity {
    private static final int PANEL=0xff101113, ORANGE=0xffff703b, LIGHT=0xfff8f9fa;
    private static final int AUTHOR=8, POST=9;
    private static final String LOCAL="location.origin==='https://boosty.to'";
    private static final ExecutorService COOKIE_IO=Executors.newSingleThreadExecutor();
    private static void persistCookies(){
        CookieManager manager=CookieManager.getInstance();
        COOKIE_IO.execute(manager::flush);
    }
    private static final class Place {
        final int section;
        final String url;
        int index;
        NativeCatalog.Snapshot snapshot;
        Place(int section,String url){this.section=section;this.url=url;}
    }
    private final ArrayDeque<Place> stack=new ArrayDeque<>();
    private Place page, loaded;
    private SharedPreferences prefs;
    private Library library;
    private Library.Entry playing;
    private UhdStage stage;
    private TvRail rail;
    private LibraryView saved;
    private SettingsView settings;
    private LocalDownloads downloads;
    private LocalPlayer localPlayer;
    private NativePlayer nativePlayer;
    private int pickRequest;
    private boolean background;
    private final SlidingStats stats=new SlidingStats();
    private NativeCatalog feed;
    private final FeedClient reader=new FeedClient();
    private final NativeListing listing=new NativeListing();
    private boolean direct,requesting,fallbackPending,openingLive;
    private final FeedClient liveReader=new FeedClient();
    private String queuedPath;
    private TextView notice, origin, metrics;
    private String observer,catalog;
    private WebView web;
    private RemotePointer pointer;
    private ProgressBar progress;
    private PlayerHud hud;
    private View video;
    private WebChromeClient.CustomViewCallback customDone;
    private boolean menu, mouse, okHeld, longPress, showingMetrics, mounted, unavailable, disposed;
    private int selected=HOME, measurement, generation, siteStart, qualityRequest;
    private final Runnable hideNotice=()->notice.setVisibility(View.GONE);
    private final Runnable hold=()->{
        if(!okHeld)return;
        longPress=true;
        if(video!=null)showMetrics(!showingMetrics);
        else if(menu||page.section==SITE||page.section==SETTINGS)setMenu(!menu);
        else if(page.section==FAV||page.section==HISTORY)star(saved.current());
        else catalogKey("'star'");
    };
    private final Runnable sample=this::sampleVideo;
    private final Runnable bookmark=new Runnable(){
        @Override public void run(){
            if(video==null||playing==null||!historyEnabled())return;
            remember();
            stage.postDelayed(this,15000);
        }
    };

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
             android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::back);
        prefs=getSharedPreferences("tv_options",MODE_PRIVATE);
        library=new Library(this);
        layout();
        localPlayer=new LocalPlayer(this,stage,hud,()->{
            if(!disposed&&!isFinishing()&&page!=null&&page.section!=SITE){
                stage.catalog(nativePlayer==null&&video==null);
                rail.setVisibility(View.VISIBLE);
            }
            immersive();
        });
        downloads=new LocalDownloads(this,uri->{
            if(disposed||isFinishing()||video!=null||page==null||page.section!=SETTINGS)return;
            pauseMedia();pointer.stop();hideNotice.run();
            rail.setVisibility(View.GONE);
            stage.catalog(false);
            localPlayer.open(uri);
        });
        stage.postOnAnimation(()->{
            if(isFinishing()||isDestroyed())return;
            visit(section(startup()),false);
        });
    }
    private int startup(){return Math.max(1,Math.min(3,prefs.getInt("startup",HOME)));}
    private boolean historyEnabled(){return prefs.getBoolean("history",true);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void immersive(){
        if(Build.VERSION.SDK_INT>=30)getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        else getWindow().getDecorView().setSystemUiVisibility(5894);
    }
    private TextView label(String name,int size,int color){
        TextView t=new TextView(this);t.setText(name);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private GradientDrawable chip(int color){
        GradientDrawable d=new GradientDrawable();d.setCornerRadius(dp(11));d.setColor(color);return d;
    }
    private void layout(){
        stage=new UhdStage(this,PANEL);

        feed=new NativeCatalog(this);feed.setTap(()->{if(!menu&&page!=null&&nativePlayer==null&&video==null)click();});
        stage.addView(feed,MATCH_PARENT,MATCH_PARENT);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ORANGE));
        progress.setVisibility(View.GONE);stage.addView(progress,MATCH_PARENT,dp(3));
        settings=new SettingsView(this);settings.setListener(this::setting);
        stage.addView(settings,MATCH_PARENT,MATCH_PARENT);
        saved=new LibraryView(this);saved.setListener(i->openSaved());
        stage.addView(saved,MATCH_PARENT,MATCH_PARENT);
        origin=label("",15,Color.WHITE);origin.setBackgroundColor(0xff733715);origin.setVisibility(View.GONE);
        stage.addView(origin,MATCH_PARENT,dp(30));
        rail=new TvRail(this);rail.setListener(this::activate);
        rail.setMotion(amount->{
            feed.slide(amount);settings.slide(amount);saved.slide(amount);
            if(web!=null&&page!=null&&page.section==SITE)
                web.setTranslationX(menu?(RailMotion.COMPACT+RailMotion.shift(amount))*getResources().getDisplayMetrics().density:0);
        });
        stage.addView(rail,new FrameLayout.LayoutParams(dp(265),MATCH_PARENT,Gravity.START));
        hud=new PlayerHud(this);stage.addView(hud,MATCH_PARENT,MATCH_PARENT);
        notice=label("",15,LIGHT);notice.setVisibility(View.GONE);notice.setBackground(chip(0xf21a1b20));
        notice.setPadding(dp(18),dp(10),dp(18),dp(10));
        FrameLayout.LayoutParams info=new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
        info.bottomMargin=dp(50);stage.addView(notice,info);
        metrics=label("",14,LIGHT);metrics.setSingleLine(false);metrics.setMaxLines(5);
        metrics.setGravity(Gravity.START);metrics.setPadding(dp(13),dp(9),dp(13),dp(9));
        metrics.setBackground(chip(0xe6101116));metrics.setVisibility(View.GONE);
        FrameLayout.LayoutParams panel=new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP|Gravity.START);
        panel.setMargins(dp(24),dp(22),dp(24),0);stage.addView(metrics,panel);
        pointer=new RemotePointer(this);stage.addView(pointer,dp(26),dp(26));
        setContentView(stage.content());
    }
    private void hint(String text,int ms){
        notice.removeCallbacks(hideNotice);notice.setText(text);notice.setVisibility(View.VISIBLE);
        if(ms>0)notice.postDelayed(hideNotice,ms);
    }
    private String asset(String file){
        try(InputStream input=getAssets().open(file);
            java.util.Scanner reader=new java.util.Scanner(input,StandardCharsets.UTF_8.name())){
            return reader.useDelimiter("\\A").next();
        }catch(IOException ignored){return "";}
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configure(){
        web=new WebView(this);web.setBackgroundColor(PANEL);web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        stage.addView(web,0,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        web.setVerticalScrollBarEnabled(false);
        pointer.attach(web);
        observer=asset("playback.js");
        catalog=asset("catalog.js");
        webMode(false);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(false);s.setMediaPlaybackRequiresUserGesture(true);
        if(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)){
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web,asset("media.js"),
                    java.util.Collections.singleton("https://boosty.to"));
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,true);
        web.setDownloadListener((url,userAgent,disposition,mime,length)->{
            if(disposed||isFinishing()||page==null||page.section!=SITE||video!=null)return;
            String current=web.getUrl();
            if(current!=null&&current.startsWith(Destinations.SITE))downloads.offer(url,userAgent,disposition,mime,length);
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame()||"https".equalsIgnoreCase(r.getUrl().getScheme()))return false;
                hint("Доступны только веб-страницы HTTPS",3000);return true;
            }
            @Override public void onPageStarted(WebView w,String url,Bitmap icon){
                if(disposed||w!=web||page==null)return;
                pickRequest++;
                generation++;mounted=false;
                String host=Uri.parse(url).getHost();
                boolean local=url.startsWith(Destinations.SITE);
                if(page.section!=SITE){
                    if(page==loaded&&nativePlayer==null&&video==null){
                        if(local)feed.begin(page.section,page.index);else offline();
                    }
                    return;
                }
                origin.setText(local?"":"Внешний сайт   ·   "+host);
                origin.setVisibility(local||video!=null?View.GONE:View.VISIBLE);
            }
            @Override public void onPageCommitVisible(WebView w,String url){if(w==web)ready(url);}
            @Override public void onPageFinished(WebView w,String url){if(w==web){ready(url);persistCookies();}}
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError error){
                if(w==web&&r.isForMainFrame()&&error.getErrorCode()!=ERROR_UNKNOWN)offline();
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                if(w!=web||disposed)return true;
                if(nativePlayer!=null){nativePlayer.close();nativePlayer=null;}
                disposed=true;generation++;leaveVideo(false);stage.removeView(w);w.destroy();
                new AlertDialog.Builder(BrowserActivity.this).setTitle("Окно Boosty было закрыто")
                    .setMessage("Открыть каталог заново?").setPositiveButton("Открыть",(d,i)->recreate())
                    .setNegativeButton("Выйти",(d,i)->finish()).setOnCancelListener(d->finish()).show();
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int value){
                if(disposed||w!=web)return;
                progress.setProgress(value);
                progress.setVisibility(value>=100||video!=null||page==null||page.section!=SITE?View.GONE:View.VISIBLE);
            }
            @Override public void onShowCustomView(View view,CustomViewCallback callback){
                if(disposed||web==null||direct||video!=null||nativePlayer!=null||background||page==null||(page.section!=SITE&&playing==null)){callback.onCustomViewHidden();return;}
                stage.catalog(false);feed.suspendArt();video=view;customDone=callback;menu=false;mouse=false;
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                hideNotice.run();rail.setVisibility(View.GONE);progress.setVisibility(View.GONE);
                origin.setVisibility(View.GONE);web.setVisibility(View.INVISIBLE);
                stage.addView(view,stage.indexOfChild(hud),new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
                view.requestFocus();pointer.attach(view);immersive();
                int resume=resumeAt();
                String message=resume>0?"↑  Продолжить с "+PlayerHud.clock(resume)+" или сменить качество     ОК  Пауза     ↓  Курсор":
                        "ОК  Пауза     ← →  10 с     ↑  Качество     ↓  Курсор     Удержать ОК  Статистика";
                hint(message,4000);
                if(playing!=null&&historyEnabled()){
                    library.remember(playing);
                    stage.postDelayed(bookmark,4000);
                }
                String preferred=prefs.getString("resolution","");
                if(playing!=null&&("480".equals(preferred)||"720".equals(preferred)||"1080".equals(preferred)))
                    quality(view,preferred,0,0,++qualityRequest,true);
            }
            @Override public void onHideCustomView(){leaveVideo(false);}
        });
    }
    private void ready(String url){
        if(disposed||web==null||direct||unavailable||page==null||!url.equals(web.getUrl()))return;
        if(page.section==SITE&&siteStart<0)siteStart=web.copyBackForwardList().getCurrentIndex();
        if(!url.startsWith(Destinations.SITE))return;
        web.evaluateJavascript(observer,null);
        if(loaded==null||loaded.section==SITE||mounted||page!=loaded)return;
        String path=Uri.parse(url).getPath();
        if(path!=null&&path.matches("/(?:app/)?(?:login|auth|oauth|signin|register)(?:/.*)?")){
            feed.login();return;
        }
        install(loaded);
    }

    private void install(Place p){
        int seq=generation;
        mounted=true;
        web.evaluateJavascript(catalog+"\n;"+LOCAL+" && window.oprawaTv?.mount("+p.section+")",val->{
            if(disposed||seq!=generation||loaded!=p)return;
            mounted="true".equals(val);
            if(!mounted){if(page==p)offline();return;}
            if(page!=p||background)holdCatalog();else scheduleRead(0);
        });
    }

    private final Runnable readFeed=this::readFeed;
    private final Runnable focusItem=()->{
        Library.Entry item=feed.current();
        if(!direct&&web!=null&&inCatalog()&&!menu&&item!=null&&feed.isVideo())
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('focus',"+JSONObject.quote(item.path)+")",null);
    };
    private boolean inCatalog(){
        return !disposed&&mounted&&!background&&!unavailable&&page==loaded&&page!=null&&page.section!=SITE
                &&nativePlayer==null&&video==null;
    }
    private void scheduleRead(long delay){
        stage.removeCallbacks(readFeed);
        if(!direct&&web!=null&&inCatalog())stage.postDelayed(readFeed,delay);
    }
    private void readFeed(){
        if(direct||web==null||!inCatalog())return;
        int seq=generation;
        web.evaluateJavascript(LOCAL+" && window.oprawaTv?.snapshot("+feed.revision()+")",value->{
            if(seq!=generation||!inCatalog())return;
            if(feed.accept(value))page.index=feed.index();
            scheduleRead(feed.pending()?320:2200);
        });
    }
    private void offline(){
        if(page==null||page.section==SITE){hint("Страница недоступна",3500);return;}
        if(page!=loaded)return;
        unavailable=true;mounted=false;
        stage.removeCallbacks(readFeed);
        feed.error();
    }
    /** The page can never draw or take focus in a native section, even during navigation. */
    private void webMode(boolean visible){
        if(visible)stage.catalog(false);
        if(!visible||!menu)web.setTranslationX(0);
        web.setAlpha(visible?1f:0f);
        web.setFocusable(visible);
        web.setFocusableInTouchMode(visible);
        web.setImportantForAccessibility(visible?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(!visible){web.clearFocus();origin.setVisibility(View.GONE);progress.setVisibility(View.GONE);}
        else web.requestFocus();
    }
    private Place section(int id){
        return new Place(id,switch(id){
            case HOME,VIDEO->Destinations.FEED;
            case SUBS->Destinations.FOLLOWING;
            case SITE->Destinations.HOME;
            default->null;
        });
    }
    private void forgetScreens(){
        for(Place place:stack)place.snapshot=null;
        if(page!=null)page.snapshot=null;
    }
    private void releaseWeb(){
        if(web==null)return;
        WebView old=web;
        web=null;mounted=false;generation++;
        pointer.attach(null);
        old.stopLoading();old.setWebChromeClient(null);old.setWebViewClient(new WebViewClient());
        stage.removeView(old);old.destroy();
    }
    private void visit(Place next,boolean push){
        pickRequest++;generation++;
        stopLiveCheck();reader.cancel();requesting=false;fallbackPending=false;queuedPath=null;
        stage.removeCallbacks(readFeed);stage.removeCallbacks(focusItem);
        if(page!=null&&page!=next&&page==loaded&&mounted&&page.section!=SITE&&page.url!=null){
            page.index=feed.index();
            page.snapshot=feed.capture();
        }
        if(next.url==null){holdCatalog();listing.reset(next.section);}
        if(push&&page!=null){stack.push(page);if(stack.size()>14)stack.removeLast();}
        if(next.section==SITE||page!=null&&page.section==SITE){
            forgetScreens();next.snapshot=null;
            if(page!=null&&page.section==SITE){
                pauseMedia();persistCookies();
                if(next.section!=SITE)releaseWeb();
            }
        }
        page=next;stage.catalog(page.section!=SITE && nativePlayer==null && video==null);menu=false;mouse=false;playing=null;hideNotice.run();pointer.stop();
        selected=page.section<=SETTINGS?page.section:HOME;
        rail.show(selected,selected,false);
        rail.setVisibility(page.section==SITE?View.GONE:View.VISIBLE);
        settings.setVisibility(View.GONE);saved.setVisibility(View.GONE);origin.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        if(web!=null)webMode(false);
        if(page.url==null||page.section==SITE){
            feed.suspendArt();feed.setVisibility(View.GONE);
        }
        if(page.section==SETTINGS){settings.show(startup(),historyEnabled(),page.index);return;}
        if(page.section==FAV||page.section==HISTORY){displayLibrary(page.index);return;}
        if(page==loaded&&web!=null&&mounted&&!unavailable&&page.section!=SITE&&!direct){
            feed.setVisibility(View.VISIBLE);feed.away(false);catalogKey("'here'");return;
        }

        loaded=page;mounted=false;direct=false;unavailable=false;
        listing.reset(page.section);
        if(page.section==SITE){
            siteStart=-1;
            if(web==null)configure();
            webMode(true);
            hint("Стрелки  Курсор     ОК  Нажать     Удержать ОК  Меню     Назад  Вернуться",4500);
            stage.post(()->{if(!disposed&&page==next&&web!=null)pointer.display();});
            web.loadUrl(page.url);
            return;
        }

        releaseWeb();
        beginCatalog(page);
        direct=true;mounted=page.snapshot!=null;
        fetchPage(null,0);
    }
    private void beginCatalog(Place target){
        feed.begin(target.section,target.index);
        if(target.snapshot!=null)feed.restore(target.snapshot);
        if(menu)feed.away(true);
    }
    private static String pathFor(Place target){
        if(target.section!=AUTHOR&&target.section!=POST)return "";
        String path=Uri.parse(target.url).getPath();
        return new Library.Entry(path,"","",0,0).path;
    }
    private void fetchPage(String cursor,int skips){
        if(disposed||requesting||!direct||page!=loaded)return;
        final Place here=page;
        final int seq=generation;
        requesting=true;
        if(cursor!=null&&!listing.getItems().isEmpty())feed.present(listing.getItems(),"more");
        else if(cursor!=null&&mounted)feed.present(java.util.Collections.emptyList(),"loading");
        reader.read(here.section,pathFor(here),cursor,result->{
            if(disposed||seq!=generation||page!=here||!direct)return;
            requesting=false;
            if(result==null){
                queuedPath=null;
                if(cursor!=null&&mounted){
                    feed.present(listing.getItems(),"retry");
                }else fallbackCatalog(here);
                return;
            }
            int before=listing.getItems().size();
            listing.append(result,android.os.SystemClock.elapsedRealtime());
            String next=listing.getNext();
            if(here.section==VIDEO&&next!=null&&listing.getItems().size()==before&&skips<3){
                fetchPage(next,skips+1);return;
            }
            mounted=true;
            feed.present(listing.getItems(),listing.getState());
            page.index=feed.index();
            if(menu)feed.away(true);
            else if(cursor==null&&here.section==AUTHOR)checkLive(false);
            String pending=queuedPath;queuedPath=null;
            if(pending!=null&&!menu&&inCatalog()&&feed.current()!=null&&pending.equals(feed.current().path))
                catalogKey("23");
        });
    }
    private void fallbackCatalog(Place here){
        if(disposed||page!=here||page!=loaded)return;
        direct=false;mounted=false;requesting=false;queuedPath=null;
        forgetScreens();listing.reset(here.section);
        beginCatalog(here);
        if(background){fallbackPending=true;return;}
        fallbackPending=false;
        if(web==null)configure();
        webMode(false);web.loadUrl(here.url);
    }
    // Only the visible author's page reads live status. Recheck access and sources on OK.
    private final Runnable liveRefresh=()->checkLive(false);
    private void stopLiveCheck(){
        stage.removeCallbacks(liveRefresh);
        liveReader.cancel();
        if(openingLive)hideNotice.run();
        openingLive=false;
    }
    private boolean authorVisible(){
        return direct&&inCatalog()&&!menu&&page.section==AUTHOR&&playing==null;
    }
    private void checkLive(boolean launch){
        if(!authorVisible()||openingLive)return;
        stage.removeCallbacks(liveRefresh);
        String path=pathFor(page);
        if(path.isEmpty())return;
        Place current=page;
        openingLive=launch;
        if(launch)hint("Подключаемся к эфиру…",10000);
        liveReader.readLive(path,status->{
            openingLive=false;
            if(page!=current||!authorVisible())return;
            if(launch)hideNotice.run();
            if(status!=null)feed.setLive(status.getAvailable());
            if(launch){
                if(status==null)hint("Не удалось проверить эфир. Нажмите ОК для повтора",3200);
                else if(!status.getAvailable())hint("Эфир больше недоступен",2600);
                else if(feed.onLive()){
                    String name=feed.authorLabel();
                    Library.Entry author=new Library.Entry(path,"Прямой эфир",name.isEmpty()?path.substring(1):name,0,0);
                    if(status.getSources().sources.isEmpty())openLiveSite(author);
                    else startPlayer(author,0,1,status.getSources(),true);
                    return;
                }
            }
            stage.postDelayed(liveRefresh,60000);
        });
    }
    private void openLiveSite(Library.Entry author){
        visit(new Place(SITE,Destinations.fromInput("boosty.to"+author.path+"/streams/video_stream")),true);
    }

    private void holdCatalog(){
        stopLiveCheck();
        stage.removeCallbacks(readFeed);stage.removeCallbacks(focusItem);feed.suspendArt();
        if(web!=null&&!direct&&mounted&&!disposed)web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('sleep')",null);
    }
    private void website(){
        if(page.section==SITE){setMenu(false);return;}
        if(direct||web==null){visit(new Place(SITE,page.url==null?Destinations.HOME:page.url),true);return;}
        if(page==loaded&&mounted){
            forgetScreens();
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.site()",null);
            stage.removeCallbacks(readFeed);stage.removeCallbacks(focusItem);
            pickRequest++;generation++;
            stack.push(page);page=loaded=section(SITE);menu=false;mounted=false;playing=null;
            rail.setVisibility(View.GONE);feed.suspendArt();feed.setVisibility(View.GONE);
            webMode(true);
            siteStart=web.copyBackForwardList().getCurrentIndex();
            pointer.display();hint("Удерживайте ОК для меню. Назад вернёт к каталогу",3200);
        }else visit(section(SITE),true);
    }
    private void displayLibrary(int index){
        saved.show(library.list(page.section==FAV),page.section==FAV,index);
        page.index=saved.index();
    }
    private void openSaved(){
        Library.Entry item=saved.current();
        if(item==null){setMenu(true);return;}
        page.index=saved.index();openEntry(item);
    }
    private void openEntry(Library.Entry item){
        if(item.path.isEmpty())return;
        visit(new Place(item.path.contains("/posts/")?POST:AUTHOR,
                Destinations.fromInput("boosty.to"+item.path)),true);
    }
    private void star(Library.Entry item){
        if(item==null||item.path.isEmpty())return;
        boolean added=library.toggle(item);
        hint(added?"Добавлено в избранное":"Удалено из избранного",2000);
        if(page.section==FAV||page.section==HISTORY)displayLibrary(saved.index());
    }
    private void setMenu(boolean show){
        if(show){queuedPath=null;stopLiveCheck();}
        if(show&&playing!=null&&video==null&&nativePlayer==null)cancelPick();
        hideNotice.run();menu=show;mouse=false;
        int active=page.section<=SETTINGS?page.section:HOME;
        selected=active;
        rail.setVisibility(show||active!=SITE?View.VISIBLE:View.GONE);
        rail.show(active,selected,show);
        if(show)pointer.stop();
        else if(active==SITE){if(web!=null)web.setTranslationX(0);pointer.display();}
        if(page==loaded&&mounted)catalogKey(show?"'away'":"'here'");
    }
    private void activate(int item){
        if(page==null||video!=null||disposed)return;
        if(item==page.section){setMenu(false);return;}
        if(item==SEARCH){setMenu(false);openAuthor();return;}
        if(item==SITE){website();return;}
        if(item==HOME)stack.clear();
        visit(section(item),item!=HOME);
    }
    private void setting(int item){
        if(item==0)prefs.edit().putInt("startup",startup()%3+1).apply();
        else if(item==1)prefs.edit().putBoolean("history",!historyEnabled()).apply();
        else if(item==2)new AlertDialog.Builder(this).setTitle("Очистить историю просмотра?")
            .setMessage("Удалятся только история и позиции просмотра на этом устройстве. Избранное останется.")
            .setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,i)->{library.clearHistory();hint("История очищена",2000);}).show();
        else if(item==3)downloads.show();
        else if(item==4){loaded=null;stack.clear();visit(section(HOME),false);return;}
        else if(item==5){visit(section(SITE),true);return;}
        else if(item==6){finish();return;}
        page.index=item;settings.show(startup(),historyEnabled(),item);
    }
    private void catalogKey(String key){
        if(!mounted||page!=loaded||disposed)return;
        if("'away'".equals(key)||"'here'".equals(key)){
            feed.away(menu);
            if(!menu){feed.resumeArt();if(authorVisible())checkLive(false);}
            if(direct||web==null)return;
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd("+key+")",null);
            scheduleRead(0);
            return;
        }
        if(!inCatalog()||menu||playing!=null)return;
        if(direct&&feed.onLive()){if("23".equals(key))checkLive(true);return;}
        Library.Entry item=feed.current();
        if("'star'".equals(key)){star(item);return;}
        if(!"23".equals(key))return;
        page.index=feed.index();
        if(feed.canOpenSite()){website();return;}
        if(direct&&requesting){
            // A background page must not delay opening a card already on screen.
            if(item==null||listing.getItems().isEmpty()){
                queuedPath=item==null?null:item.path;
                return;
            }
            reader.cancel();requesting=false;queuedPath=null;
            feed.cancelPageWait();
            feed.present(listing.getItems(),listing.getState());
        }
        if(feed.more()){
            if(direct){if(listing.getNext()!=null)fetchPage(listing.getNext(),0);return;}
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('more')",v->scheduleRead(50));return;
        }
        if(item==null)return;
        if(page.section==SUBS){openEntry(item);return;}
        if(!feed.isVideo()){openSitePost(item);return;}
        Library.Entry old=historyEnabled()?library.get(item.path):null;
        stopLiveCheck();
        playing=old!=null?old:item;
        pickVideo(playing,-1);
    }
    private void webPlayback(Library.Entry item,int request){
        web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('open',"+JSONObject.quote(item.path)+")",ready->{
            if(!inCatalog()||menu||request!=pickRequest||playing!=item)return;
            if("true".equals(ready)){
                pointer.centerClick();
                // Recover a failed browser gesture without navigating away from the native screen.
                stage.postDelayed(()->{
                    if(inCatalog()&&playing==item&&request==pickRequest){
                        cancelPick();hint("Плеер недоступен. Откройте запись через «Сайт Boosty»",3000);
                    }
                },5500);
            }else {cancelPick();openSitePost(item);}
        });
    }
    private void pickVideo(Library.Entry item,int part){
        if(!mounted||page!=loaded||disposed||nativePlayer!=null||video!=null||background)return;
        final Place here=page;
        final int request=++pickRequest;
        if(direct){
            FeedItem row=listing.fresh(item.path,android.os.SystemClock.elapsedRealtime());
            if(row!=null&&!row.getSources().isEmpty()){
                directChoice(item,part,row,request);
                return;
            }
            reader.read(POST,item.path,null,result->{
                if(disposed||background||page!=here||!direct||request!=pickRequest||nativePlayer!=null||video!=null)return;
                if(result==null||result.getItems().isEmpty()){
                    android.app.Dialog retry=PlayerMenu.create(this,"Видео недоступно",
                            java.util.Arrays.asList("Повторить","Открыть на сайте Boosty"),-1,index->{
                                if(request!=pickRequest||!inCatalog()||menu)return;
                                if(index==0)pickVideo(item,part);
                                else {cancelPick();openSitePost(item);}
                            });
                    retry.setOnCancelListener(d->cancelPick());
                    retry.setOnDismissListener(d->immersive());
                    retry.show();
                    return;
                }
                directChoice(item,part,result.getItems().get(0),request);
            });
            return;
        }
        String query=LOCAL+" && window.oprawaPick?.("+JSONObject.quote(item.path)+","+Math.max(0,part)+")";
        web.evaluateJavascript(query,raw->{
            if(disposed||background||page!=here||pickRequest!=request||video!=null||nativePlayer!=null)return;
            PlaybackPolicy choice=new PlaybackPolicy();
            int count=0;
            try{
                if(raw!=null&&raw.startsWith("[")&&raw.length()<220000){
                    JSONArray result=new JSONArray(raw);
                    count=Math.min(16,result.getInt(0));
                    JSONArray entries=result.getJSONArray(1);
                    for(int i=0;i<Math.min(16,entries.length());i++){
                        JSONArray v=entries.optJSONArray(i);
                        if(v!=null)choice.add(v.optString(0),v.optString(1));
                    }
                }
            }catch(JSONException ignored){choice.sources.clear();}
            playChoice(item,part,count,choice,request);
        });
    }
    private void directChoice(Library.Entry item,int part,FeedItem row,int request){
        int count=row.getSources().size();
        int slot=Math.max(0,part);
        PlaybackPolicy choice=new PlaybackPolicy();
        if(slot<count)choice.sources.putAll(row.getSources().get(slot).sources);
        playChoice(item,part,count,choice,request);
    }
    private void playChoice(Library.Entry item,int part,int count,PlaybackPolicy choice,int request){
        if(count>1&&part<0){
            String[] parts=new String[count];
            for(int n=0;n<count;n++)parts[n]="Видео "+(n+1);
            android.app.Dialog picker=PlayerMenu.create(this,"Что смотреть?",java.util.Arrays.asList(parts),
                    -1,i->pickVideo(item,i));
            picker.setOnCancelListener(d->cancelPick());
            picker.setOnDismissListener(d->immersive());
            picker.show();
            return;
        }
        if(choice.sources.isEmpty()){
            if(direct||part>0){cancelPick();openSitePost(item);return;}
            webPlayback(item,request);
            return;
        }
        startPlayer(item,part,count,choice,false);
    }
    private void startPlayer(Library.Entry item,int part,int count,PlaybackPolicy choice,boolean live){
        final boolean track=!live&&part<=0;
        int start=track?resumeAt():0;
        if(track&&historyEnabled())library.remember(item);
        holdCatalog();
        if(web!=null){
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('restore')",null);
            pauseMedia();web.onPause();web.setVisibility(View.INVISIBLE);
        }
        rail.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);hideNotice.run();pointer.stop();
        String title=item.title+(count>1?"   ·   Видео "+(part+1):"");
        stage.catalog(false);
        nativePlayer=new NativePlayer(this,stage,prefs,choice,title,item.author,feed.portrait(),
            direct?FeedClient.USER_AGENT:web.getSettings().getUserAgentString(),
            new NativePlayer.Host(){
                @Override public boolean favorite(){return library.favorite(item.path);}
                @Override public boolean toggleFavorite(){return library.toggle(item);}
                @Override public void author(){
                    int end=item.path.indexOf('/',1);
                    String path=end>0?item.path.substring(0,end):item.path;
                    exit(false);
                    if(!disposed&&!isFinishing()&&!background)
                        openEntry(new Library.Entry(path,item.author,item.author,0,0));
                }
                @Override public void exit(boolean website){
                    nativePlayer=null;playing=null;
                    if(!disposed && !isFinishing())stage.catalog(page!=null && page.section!=SITE);
                    if(disposed||isFinishing())return;
                    if(web!=null){web.setVisibility(View.VISIBLE);webMode(false);}
                    rail.setVisibility(View.VISIBLE);immersive();
                    if(!background&&web!=null)web.onResume();
                    if(website&&live)openLiveSite(item);
                    else if(website)openSitePost(item);
                    else if(!background)catalogKey("'here'");
                }
                @Override public void save(int seconds,int length){
                    if(track&&historyEnabled()&&!disposed)
                        library.remember(new Library.Entry(item.path,item.title,item.author,seconds,length));
                }
                @Override public void immersive(){BrowserActivity.this.immersive();}
            },live);
        nativePlayer.open(start*1000L);
    }
    private void openSitePost(Library.Entry item){
        visit(new Place(SITE,Destinations.fromInput("boosty.to"+item.path)),true);
    }
    private void cancelPick(){
        pickRequest++;playing=null;queuedPath=null;
        if(!disposed&&!direct&&web!=null&&mounted)web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('restore')",null);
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
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Поиск автора по адресу")
                .setView(input)
                .setPositiveButton("Открыть", null).setNegativeButton("Отмена", null).create();
        dialog.setOnShowListener(d -> {
            View open = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            open.setOnClickListener(v -> {
                String url = Destinations.fromInput(text.getText().toString());
                if (url == null) { text.setError("Укажите имя автора или ссылку https://boosty.to/…"); return; }
                dialog.dismiss();
                String path=Uri.parse(url).getPath();
                boolean safeBookmark=path!=null&&!new Library.Entry(path,"","",0,0).path.isEmpty();
                int type=safeBookmark?(path.contains("/posts/")?POST:AUTHOR):SITE;
                visit(new Place(type,url),true);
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

    private void showMetrics(boolean show) {
        measurement++;
        stats.reset();
        showingMetrics = show;
        metrics.removeCallbacks(sample);
        metrics.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        hideNotice.run();
        metrics.setText("Статистика видео…");
        sampleVideo();
    }

    private void sampleVideo() {
        if (video == null || !showingMetrics) return;
        final int request = measurement;
        web.evaluateJavascript("location.origin === 'https://boosty.to' && typeof window.oprawaPlayback === 'function' ? window.oprawaPlayback() : null", value -> {
            if (request != measurement || !showingMetrics || video == null) return;
            String label = PlaybackSample.label(value);
            if (label.isEmpty()) label = "Плеер не передаёт статистику";
            else {
                String recent=stats.update(value,android.os.SystemClock.elapsedRealtime());
                if(recent!=null&&!recent.isEmpty())label+="\n"+recent;
            }
            if (!TextUtils.equals(metrics.getText(), label)) metrics.setText(label);
            metrics.postDelayed(sample, 1500);
        });
    }


    private int resumeAt(){
        return playing!=null&&playing.position>=5&&playing.position+8<playing.duration?playing.position:0;
    }
    private void savePosition(Library.Entry item,String raw){
        if(!historyEnabled()||item==null)return;
        PlayerHud.Sample sample=PlayerHud.Sample.parse(raw);
        if(sample!=null&&sample.duration>0&&sample.position>0)
            library.remember(new Library.Entry(item.path,item.title,item.author,sample.position,sample.duration));
    }
    private void remember(){
        if(disposed||playing==null||video==null||!historyEnabled())return;
        Library.Entry current=playing;
        web.evaluateJavascript(LOCAL+" && window.oprawaControl?.('info')",raw->savePosition(current,raw));
    }
    private void control(String key){
        View source=video;
        int pos=resumeAt();
        String action="resume".equals(key)&&pos>0?Integer.toString(pos):"'"+key+"'";
        hideNotice.run();
        web.evaluateJavascript(LOCAL+" && window.oprawaControl?.("+action+")",raw->{
            if(video==null||video!=source||disposed)return;
            if(hud.show(key,raw)){savePosition(playing,raw);return;}
            if(key.equals("toggle")||key.equals("play"))pointer.centerClick();
            else hint("↓  Курсор для управления плеером Boosty",2600);
        });
    }
    private void leaveVideo(boolean requested){
        if(video==null)return;
        stage.removeCallbacks(bookmark);remember();
        if(!disposed&&playing!=null)pauseMedia();
        WebChromeClient.CustomViewCallback done=customDone;
        showMetrics(false);hideNotice.run();hud.hide();mouse=false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stage.removeView(video);video=null;customDone=null;playing=null;
        if(requested&&done!=null)done.onCustomViewHidden();
        if(disposed)return;
        stage.catalog(page.section!=SITE && nativePlayer==null);
        web.setVisibility(View.VISIBLE);webMode(page.section==SITE);pointer.attach(web);
        if(page.section==SITE){
            if(origin.length()>0)origin.setVisibility(View.VISIBLE);
            pointer.display();
        }else{
            rail.setVisibility(View.VISIBLE);
            web.evaluateJavascript(LOCAL+" && window.oprawaTv?.cmd('restore')",null);
            if(!background)catalogKey("'here'");
        }
    }
    private void switchMouse(){
        mouse=!mouse;hud.hide();
        if(mouse){pointer.display();hint("ОК  Нажать     Назад  Вернуть управление видео",3200);}
        else{pointer.stop();hint("ОК  Пауза     ← →  10 с",2000);}
    }
    private void playerOptions(){
        hud.hide();hideNotice.run();
        int pos=resumeAt();
        qualityRequest++;
        String[] choices={"720p","480p","1080p","Авто","Позиция и запас видео"};
        if(pos>0)choices=new String[]{"Продолжить с "+PlayerHud.clock(pos),"720p","480p","1080p","Авто","Позиция и запас видео"};
        View source=video;
        new AlertDialog.Builder(this).setTitle("Качество видео")
                .setItems(choices,(d,i)->{
                    if(source!=video||disposed)return;
                    int which=i-(pos>0?1:0);
                    if(which<0)control("resume");
                    else if(which==4)control("info");
                    else{
                        String value=new String[]{"720","480","1080","auto"}[which];
                        quality(source,value,0,0,++qualityRequest,false);
                    }
                }).setOnDismissListener(d->immersive()).show();
    }
    private void quality(View source,String value,int previous,int tries,int request,boolean restoring){
        if(source!=video||disposed||isFinishing()||qualityRequest!=request)return;
        web.evaluateJavascript(LOCAL+" && window.oprawaQuality?.('"+value+"',"+previous+")",raw->{
            if(source!=video||disposed||qualityRequest!=request)return;
            int step;
            try{step=Integer.parseInt(raw);}catch(NumberFormatException e){step=-1;}
            if(step==10){
                if(!restoring){
                    prefs.edit().putString("resolution","auto".equals(value)?"":value).apply();
                    hint("Выбор сохранён   ·   "+("auto".equals(value)?"Авто":value+"p"),2500);
                }
            }else if(step>3||tries>=14){
                if(!restoring||previous>0)hint("Качество недоступно.   ↓  Курсор для меню Boosty",3500);
            }else{
                final int next=step<0?previous:step;
                stage.postDelayed(()->quality(source,value,next,tries+1,request,restoring),220);
            }
        });
    }
    private void back(){
        if(nativePlayer!=null){nativePlayer.back();return;}
        if(localPlayer!=null&&localPlayer.visible()){localPlayer.close();return;}
        if(disposed||page==null){finish();return;}
        if(video!=null){
            if(mouse)switchMouse();
            else if(showingMetrics)showMetrics(false);
            else leaveVideo(true);
        }else if(menu)setMenu(false);
        else if(page.section==SITE&&siteStart>=0&&web.canGoBack()&&web.copyBackForwardList().getCurrentIndex()>siteStart)web.goBack();
        else if(!stack.isEmpty())visit(stack.pop(),false);
        else if(page.section!=HOME)visit(section(HOME),false);
        else finish();
    }
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed(){back();}
    private void click(){
        if(menu)activate(selected);
        else if(video!=null){
            if(mouse)pointer.click();else control("toggle");
        }else if(page.section==SETTINGS)setting(settings.index());
        else if(page.section==FAV||page.section==HISTORY)openSaved();
        else if(page.section==SITE){hideNotice.run();pointer.click();}
        else if(unavailable){Place retry=page;loaded=null;visit(retry,false);}
        else if(mounted)catalogKey("23");
        else if(feed.canOpenSite())website();
    }
    private void move(int key,KeyEvent e){
        queuedPath=null;
        boolean initial=e.getRepeatCount()==0;
        if(menu){
            if(key==KEYCODE_DPAD_RIGHT){if(initial)activate(selected);return;}
            int d=key==KEYCODE_DPAD_UP?-1:key==KEYCODE_DPAD_DOWN?1:0;
            selected=rail.next(selected,d);
            rail.show(page.section<=SETTINGS?page.section:HOME,selected,true);return;
        }
        if(video!=null){
            if(mouse){pointer.move(e);return;}
            if(key==KEYCODE_DPAD_DOWN){if(initial)switchMouse();return;}
            if(key==KEYCODE_DPAD_UP){if(initial)playerOptions();return;}
            if(e.getRepeatCount()%5==0)control(key==KEYCODE_DPAD_LEFT?"back":"forward");
        }else if(page.section==SITE)pointer.move(e);
        else if(page.section==SETTINGS){
            if(!settings.move(key))setMenu(true);page.index=settings.index();
        }else if(page.section==FAV||page.section==HISTORY){
            if(!saved.move(key))setMenu(true);page.index=saved.index();
        }else if(!mounted){
            if(key==KEYCODE_DPAD_LEFT)setMenu(true);
        }else if(e.getRepeatCount()%2==0){
            if(playing!=null)cancelPick();
            if(openingLive){stopLiveCheck();stage.postDelayed(liveRefresh,60000);}
            if(!feed.move(key))setMenu(true);
            if(!menu&&direct&&!requesting&&feed.nearEnd()&&listing.getNext()!=null)
                fetchPage(listing.getNext(),0);
            page.index=feed.index();
            stage.removeCallbacks(focusItem);
            if(!menu&&!direct)stage.postDelayed(focusItem,65);
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(nativePlayer!=null){
            if(nativePlayer.key(e))return true;
            return super.dispatchKeyEvent(e);
        }
        if(localPlayer!=null&&localPlayer.visible()){
            if(localPlayer.handle(e))return true;
            return super.dispatchKeyEvent(e);
        }
        if(page==null||disposed)return super.dispatchKeyEvent(e);
        int k=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN,first=down&&e.getRepeatCount()==0;
        if(k==KEYCODE_ESCAPE){if(first)back();return true;}
        if(k==KEYCODE_MENU){
            if(first){if(video==null)setMenu(!menu);else switchMouse();}
            return true;
        }
        if(k==KEYCODE_SEARCH&&video==null){if(first)activate(SEARCH);return true;}
        if(k==KEYCODE_DPAD_CENTER||k==KEYCODE_ENTER||k==KEYCODE_NUMPAD_ENTER){
            if(first){
                pointer.release();okHeld=true;longPress=false;stage.postDelayed(hold,540);
            }else if(!down){
                stage.removeCallbacks(hold);
                boolean shortPress=okHeld&&!longPress&&!e.isCanceled();
                okHeld=false;
                if(shortPress)click();
            }
            return true;
        }
        if(k>=KEYCODE_DPAD_UP&&k<=KEYCODE_DPAD_RIGHT){
            if(!down)pointer.release();else move(k,e);
            return true;
        }
        if(k==KEYCODE_PAGE_UP||k==KEYCODE_PAGE_DOWN){
            if(first&&!menu&&video==null){
                if(page.section==SITE)pointer.scroll(k==KEYCODE_PAGE_UP?-1:1);
                else if(page.section==FAV||page.section==HISTORY)saved.move(k);
                else move(k==KEYCODE_PAGE_UP?KEYCODE_DPAD_UP:KEYCODE_DPAD_DOWN,e);
            }
            return true;
        }
        if(video!=null){
            String action=switch(k){
                case KEYCODE_MEDIA_PLAY_PAUSE->"toggle";
                case KEYCODE_MEDIA_PLAY->"play";
                case KEYCODE_MEDIA_PAUSE->"pause";
                case KEYCODE_MEDIA_FAST_FORWARD->"forward";
                case KEYCODE_MEDIA_REWIND->"back";
                default->null;
            };
            if(action!=null){if(first)control(action);return true;}
        }
        return super.dispatchKeyEvent(e);
    }
    private void pauseMedia(){
        if(web!=null&&!disposed)web.evaluateJavascript("document.querySelectorAll('video,audio').forEach(m=>m.pause());"+
            "if ("+LOCAL+") window.oprawaPause?.()",null);
    }
    @Override protected void onResume(){
        super.onResume();background=false;
        if(nativePlayer!=null){nativePlayer.resume();immersive();return;}
        if(web!=null&&!disposed)web.onResume();immersive();
        if(fallbackPending&&page==loaded&&!direct)fallbackCatalog(page);
        if(!disposed&&page!=null&&page==loaded&&mounted&&video==null&&!menu)catalogKey("'here'");
        if(playing!=null){stage.removeCallbacks(bookmark);stage.postDelayed(bookmark,4000);}
    }
    @Override protected void onPause(){
        background=true;
        if(nativePlayer!=null)nativePlayer.pause();
        else if(video==null)cancelPick();
        if(localPlayer!=null&&localPlayer.visible())localPlayer.pause();
        qualityRequest++;
        holdCatalog();
        stage.removeCallbacks(hold);stage.removeCallbacks(bookmark);
        okHeld=false;pointer.stop();remember();pauseMedia();
        if(web!=null&&!disposed)web.onPause();
        showMetrics(false);if(web!=null)persistCookies();super.onPause();
    }
    @Override protected void onDestroy(){
        stopLiveCheck();liveReader.close();reader.close();
        if(nativePlayer!=null){nativePlayer.close();nativePlayer=null;}
        if(localPlayer!=null&&localPlayer.visible())localPlayer.close();
        stage.removeCallbacks(readFeed);stage.removeCallbacks(focusItem);stage.removeCallbacks(bookmark);feed.close();
        leaveVideo(true);
        if(!disposed)releaseWeb();
        disposed=true;
        super.onDestroy();
    }
}
