package tv.oprawa.boosty2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import static tv.oprawa.boosty2.PlayerControls.Action;
import static tv.oprawa.boosty2.PlayerControls.Action.*;

/** OprawaTube layout in 960 x 540 units. The SurfaceView remains a separate video layer. */
@SuppressLint("ViewConstructor")
final class NativeHud extends FrameLayout {
    private static final int LIGHT=0xfff7f8f9, SOFT=0xffdadee3, ORANGE=0xffff682e;
    private static final int INK=0xff101214, BUTTON=0xff25272b, GROUP=0xe5131416;
    private static final int LEFT=38, RIGHT=922;
    private final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final TextPaint type=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint headline=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG), shade=new Paint(), pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path moon=new Path(), heart=new Path(), play=new Path(), portrait=new Path();
    private final ProgressBar loading;
    private final Runnable reveal=this::revealLoading, conceal=this::hideLoading;
    private final SimpleDateFormat time=new SimpleDateFormat("HH:mm",Locale.ROOT);
    private boolean visible, playing, buffering, seekable, seeking, favorite, night, metrics, live;
    private long shownAt, minute=-1;
    private float currentX, bufferedX, pendingX, statsWidth, edge;
    private Action focus=PLAY;
    private android.graphics.Bitmap portraitImage;
    private final Path portraitMask=new Path();
    private final android.graphics.Rect crop=new android.graphics.Rect();
    private final android.graphics.RectF bounds=new android.graphics.RectF();
    private final Paint imagePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private StaticLayout title;
    private String author="", initial="", wallTime="", quality="", speed="", position="", duration="", pending="", details="";
    private String[] rows=new String[0];

    NativeHud(Context context) {
        super(context);
        setWillNotDraw(false);
        setFocusable(false);
        type.setTypeface(medium);
        headline.setTypeface(Typeface.DEFAULT_BOLD);
        headline.setTextSize(27);
        headline.setColor(LIGHT);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.95f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        moon.moveTo(-2,-9.5f);
        moon.cubicTo(-13,-7,-11,10,0,9.5f);
        moon.cubicTo(4,9.5f,8,7,9.5f,2);
        moon.cubicTo(2,5,-5,-2,-2,-9.5f);
        moon.close();
        heart.moveTo(0,9);
        heart.cubicTo(-4,5,-10,1,-10,-3.5f);
        heart.cubicTo(-10,-9,-3,-11,0,-6);
        heart.cubicTo(3,-11,10,-9,10,-3.5f);
        heart.cubicTo(10,1,4,5,0,9);
        heart.close();
        portrait.moveTo(-8.5f,9);
        portrait.cubicTo(-8.5f,0,8.5f,0,8.5f,9);
        portrait.close();
        play.moveTo(-6,-10);play.lineTo(10,0);play.lineTo(-6,10);play.close();
        shade.setShader(new LinearGradient(0,0,0,540,new int[]{
            0x98000000,0x00000000,0x00000000,0x88000000,0xb8000000,0xfa000000
        },new float[]{0,.26f,.46f,.68f,.82f,1}, Shader.TileMode.CLAMP));
        loading=new ProgressBar(context);
        loading.setIndeterminate(true);
        loading.setIndeterminateTintList(ColorStateList.valueOf(ORANGE));
        GradientDrawable disk=new GradientDrawable();
        disk.setShape(GradientDrawable.OVAL);
        disk.setColor(0xe5111317);
        loading.setBackground(disk);
        loading.setContentDescription("Загрузка");
        loading.setVisibility(GONE);
        addView(loading,new LayoutParams(1,1,Gravity.CENTER));
    }
    void title(String text,String by,android.graphics.Bitmap avatar){
        portraitImage=avatar;
        String name=oneLine(text);
        if(name.isEmpty())name="Boosty";
        title=StaticLayout.Builder.obtain(name,0,name.length(),headline,RIGHT-LEFT)
                .setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
        if(avatar!=null){
            float cy=347+title.getLineBaseline(0)-title.getLineBaseline(title.getLineCount()-1);
            int w=avatar.getWidth(),h=avatar.getHeight(),d=Math.min(w,h);
            crop.set((w-d)/2,(h-d)/2,(w+d)/2,(h+d)/2);
            bounds.set(38,cy-15,68,cy+15);
            portraitMask.rewind();
            portraitMask.addCircle(53,cy,15,Path.Direction.CW);
        }
        author=clipped(oneLine(by),16,RIGHT-78);
        if(author.isEmpty())author="Boosty";
        initial=author.substring(0,author.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT);
    }
    void controls(boolean show,boolean dim){
        if(show==visible&&dim==night)return;
        visible=show;
        night=dim;
        invalidate();
    }
    void buffering(boolean busy){
        if(buffering==busy)return;
        buffering=busy;
        removeCallbacks(reveal);
        removeCallbacks(conceal);
        if(busy){
            if(loading.getVisibility()!=VISIBLE)postDelayed(reveal,350);
        }else if(loading.getVisibility()==VISIBLE){
            postDelayed(conceal,Math.max(0,400-(SystemClock.uptimeMillis()-shownAt)));
        }
    }
    void updateLive(boolean play,PlayerControls controls,String quality,boolean stats){
        live=true;
        this.quality=quality;
        playing=play;focus=controls.focus();metrics=stats;
        seeking=seekable=false;
        refresh();
    }
    void update(long pos,long length,long buffered,boolean play,String quality,float rate,
                PlayerControls controls,boolean star,boolean stats){
        live=false;
        this.quality=quality;
        this.speed=rate==1f?"":Float.toString(rate).replace('.',',')+"×";
        playing=play;focus=controls.focus();favorite=star;metrics=stats;
        seekable=length>0;
        seeking=controls.seeking()&&seekable;
        edge=length>=3600000?105:87;
        pos=Math.max(0,pos);
        position=clock(pos);
        duration=seekable?clock(length):"";
        currentX=x(pos,length);
        bufferedX=x(Math.max(pos,buffered),length);
        if(seeking){
            pendingX=x(controls.target(),length);
            pending=clock(controls.target());
        }
        refresh();
    }
    private void refresh(){
        long now=System.currentTimeMillis();
        if(now/60000!=minute){
            minute=now/60000;
            wallTime=time.format(new Date(now));
        }
        invalidate();
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float s = Math.min(w / 960f, h / 540f);
        int side = Math.max(1, Math.round(58 * s)), pad = Math.round(13 * s);
        loading.setPadding(pad, pad, pad, pad);
        loading.setLayoutParams(new LayoutParams(side, side, Gravity.CENTER));
    }

    void stats(String text) {
        String value = text == null ? "" : text.trim();
        if (value.equals(details)) return;
        details = value;
        rows = value.isEmpty() ? new String[0] : value.split("\\r?\\n", 8);
        statsWidth = 144;
        for (int i = 0; i < rows.length; i++) {
            rows[i] = clipped(oneLine(rows[i]), 14, 366);
            statsWidth = Math.max(statsWidth, type.measureText(rows[i]) + 30);
        }
        invalidate();
    }

    private void revealLoading() {
        if (!buffering || !isAttachedToWindow()) return;
        shownAt = SystemClock.uptimeMillis();
        loading.setVisibility(VISIBLE);
    }

    private void hideLoading() {
        if (!buffering) loading.setVisibility(GONE);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(reveal);
        removeCallbacks(conceal);
        loading.setVisibility(GONE);
        buffering = false;
        super.onDetachedFromWindow();
    }

    private static String clock(long ms) {
        long seconds = ms / 1000, hours = seconds / 3600, m = seconds / 60 % 60, s = seconds % 60;
        return (hours > 0 ? hours + ":" + (m < 10 ? "0" : "") : "") +
                m + (s < 10 ? ":0" : ":") + s;
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace('\n',' ').replace('\r',' ').trim();
    }

    private String clipped(String value, int size, float width) {
        type.setTextSize(size);
        return TextUtils.ellipsize(value, type, Math.max(1, width), TextUtils.TruncateAt.END).toString();
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        fill.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, fill);
    }

    private void label(Canvas c, String text, float x, float base, float size, int color, Paint.Align align) {
        type.setTextSize(size);
        type.setColor(color);
        type.setTextAlign(align);
        c.drawText(text, x, base, type);
    }


    private float x(long time,long length){
        return edge+(960-2*edge)*Math.min(1f,Math.max(0,time)/(float)Math.max(1,length));
    }

    @Override protected void onDraw(Canvas c){
        if(night)c.drawColor(0x60000000);
        if(!visible&&rows.length==0)return;
        float scale=Math.min(getWidth()/960f,getHeight()/540f);
        c.save();
        c.translate((getWidth()-960*scale)/2,(getHeight()-540*scale)/2);
        c.scale(scale,scale);
        if(visible){
            c.drawRect(0,0,960,540,shade);
            if(!seeking){
                label(c,wallTime,RIGHT,42,19,LIGHT,Paint.Align.RIGHT);
                if(title!=null){
                    int y=397-title.getLineBaseline(title.getLineCount()-1);
                    float by=y+title.getLineBaseline(0)-50;
                    if(portraitImage!=null){
                        c.save();c.clipPath(portraitMask);
                        c.drawBitmap(portraitImage,crop,bounds,imagePaint);
                        c.restore();
                    }else{
                        fill.setColor(0xffdb4c15);
                        c.drawCircle(53,by,15,fill);
                        label(c,initial,53,by+5.5f,16,LIGHT,Paint.Align.CENTER);
                    }
                    label(c,author,77,by+5.5f,16,LIGHT,Paint.Align.LEFT);
                    c.save();c.translate(LEFT,y);title.draw(c);c.restore();
                }
                if(live)livePanel(c);
                else {
                    box(c,38,453,239,507,27,GROUP);
                    button(c,NIGHT,65,22);
                    button(c,AUTHOR,114,22);
                    button(c,INFO,163,22);
                    button(c,FAVORITE,212,22);
                    button(c,PLAY,480,28);
                    box(c,738,453,922,507,27,GROUP);
                    button(c,QUALITY,781,38);
                    button(c,SPEED,846,22);
                    button(c,SETTINGS,895,22);
                }
            }
            if(!live)timeline(c);
        }
        if(rows.length>0)drawStats(c);
        c.restore();
    }

    private void livePanel(Canvas c){
        String text=!playing?"Эфир на паузе":buffering?"Подключение":"В эфире";
        type.setTextSize(14);
        float right=LEFT+type.measureText(text)+36;
        box(c,LEFT,21,right,49,7,playing&&!buffering?0xffcc203b:0xf028292e);
        fill.setColor(playing&&!buffering?LIGHT:ORANGE);
        c.drawCircle(LEFT+13,35,3.5f,fill);
        label(c,text,LEFT+23,40,14,LIGHT,Paint.Align.LEFT);
        box(c,38,453,141,507,27,GROUP);
        button(c,NIGHT,65,22);
        button(c,INFO,114,22);
        button(c,PLAY,480,28);
        box(c,787,453,922,507,27,GROUP);
        button(c,QUALITY,830,38);
        button(c,SETTINGS,895,22);
    }

    private void timeline(Canvas c){
        int y=seeking?481:422;
        label(c,position,LEFT,y+5,14,LIGHT,Paint.Align.LEFT);
        if(!seekable)return;
        label(c,duration,RIGHT,y+5,14,LIGHT,Paint.Align.RIGHT);
        float r=seeking?3:2;
        float end=seeking?pendingX:currentX;
        box(c,edge,y-r,960-edge,y+r,r,0x68ffffff);
        box(c,edge,y-r,bufferedX,y+r,r,0x99ffffff);
        box(c,edge,y-r,end,y+r,r,ORANGE);
        if(seeking){
            float bx=Math.max(LEFT+45,Math.min(RIGHT-45,pendingX));
            box(c,bx-45,406,bx+45,442,11,LIGHT);
            label(c,pending,bx,430,16,INK,Paint.Align.CENTER);
            fill.setColor(LIGHT);c.drawCircle(currentX,y,4,fill);
        }
        fill.setColor(ORANGE);
        c.drawCircle(end,y,seeking?8:6,fill);
    }

    private void button(Canvas c,Action action,int x,int half){
        c.save();
        c.translate(x,480);
        boolean selected=focus==action;
        int color=selected?INK:LIGHT, r=action==PLAY?28:22;
        box(c,-half,-r,half,r,r,selected?LIGHT:BUTTON);
        fill.setColor(color);
        pen.setColor(color);
        switch(action){
            case PLAY -> {
                if(playing){
                    box(c,-8,-10,-3,10,1.3f,color);
                    box(c,3,-10,8,10,1.3f,color);
                }else c.drawPath(play,fill);
            }
            case QUALITY -> label(c,quality,0,5,14,color,Paint.Align.CENTER);
            case AUTHOR -> {
                c.drawCircle(0,-4.5f,4,pen);
                c.drawPath(portrait,pen);
            }
            case NIGHT -> {
                if(night){fill.setColor(ORANGE);c.drawPath(moon,fill);}
                else c.drawPath(moon,pen);
            }
            case FAVORITE -> {
                if(favorite){fill.setColor(ORANGE);c.drawPath(heart,fill);}
                else c.drawPath(heart,pen);
            }
            case INFO -> {
                c.drawCircle(0,0,9.5f,pen);
                c.drawLine(0,0,0,5,pen);
                c.drawCircle(0,-4.5f,1.2f,fill);
                if(metrics)box(c,-6,14,6,16,1,ORANGE);
            }
            case SPEED -> {
                if(speed.isEmpty()){
                    c.drawArc(-10,-8.5f,10,11.5f,144,252,false,pen);
                    c.drawLine(0,1.5f,4.7f,-3.2f,pen);
                    c.drawCircle(0,1.5f,1.9f,fill);
                }else label(c,speed,0,4.5f,speed.length()>4?11:13,color,Paint.Align.CENTER);
            }
            case SETTINGS -> {
                for(int i=-1;i<=1;i++){
                    int y=i*7, cx=i==0?4:-4;
                    c.drawLine(-10,y,cx-3,y,pen);
                    c.drawLine(cx+3,y,10,y,pen);
                    c.drawCircle(cx,y,2.4f,pen);
                }
            }
        }
        c.restore();
    }
    private void drawStats(Canvas c) {
        float top = live&&visible?61:28;
        box(c, LEFT, top, LEFT+statsWidth, top+45+rows.length*20, 13, 0xee111317);
        box(c, LEFT+15, top+13, LEFT+18, top+27, 1.5f, ORANGE);
        label(c, "Статистика", LEFT+26, top+25, 15, LIGHT, Paint.Align.LEFT);
        for (int i=0; i<rows.length; i++) {
            label(c, rows[i], LEFT+15, top+46+i*20, 14, SOFT, Paint.Align.LEFT);
        }
    }
}
