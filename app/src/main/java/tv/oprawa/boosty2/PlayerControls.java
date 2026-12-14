package tv.oprawa.boosty2;

/** Pure remote state. A timeline preview never talks to a decoder. */
final class PlayerControls {
    enum Action { NIGHT, AUTHOR, INFO, FAVORITE, PLAY, QUALITY, SPEED, SETTINGS }
    private static final Action[] ORDER=Action.values();
    private static final Action[] LIVE={Action.NIGHT,Action.INFO,Action.PLAY,Action.QUALITY,Action.SETTINGS};
    private static final long TIMEOUT=3500;
    private final Action[] actions;
    private final boolean live;
    private final int playIndex;
    private int index;
    private boolean bar, resume;
    private long hideAt, preview=-1, duration;

    PlayerControls(){this(false);}
    PlayerControls(boolean live){
        this.live=live;
        actions=live?LIVE:ORDER;
        index=playIndex=java.util.Arrays.asList(actions).indexOf(Action.PLAY);
    }

    boolean seeking(){return preview>=0;}
    long target(){return preview;}
    boolean resumePlayback(){return seeking()&&resume;}
    boolean visible(){return bar;}
    Action focus(){return actions[index];}
    void show(long now){
        if(seeking())return;
        if(!bar)index=playIndex;
        bar=true;
        hideAt=now+TIMEOUT;
    }
    void hide(){
        bar=false;
        index=playIndex;
    }
    void expire(long now,boolean playing,boolean busy){
        if(bar&&playing&&!busy&&now>=hideAt)hide();
    }
    void move(int dir,long now){
        if(!bar)return;
        index=Math.max(0,Math.min(actions.length-1,index+Integer.signum(dir)));
        show(now);
    }
    boolean begin(long position,long length,boolean playing){
        // A live manifest can have a positive, seekable DVR window. It is not a recording.
        if(live||length<=1000||seeking())return false;
        duration=length;
        resume=playing;
        preview=Math.max(0,Math.min(length-1000,position));
        bar=false;
        return true;
    }
    void step(int direction,long heldMs){
        if(seeking())preview=PlaybackPolicy.target(preview,duration,direction,heldMs);
    }
    /** Consume exactly once. A negative result means that the decoder must stay put. */
    long finish(boolean confirm,boolean returnToBar,long now){
        if(!seeking())return -1;
        long to=confirm?preview:-1;
        preview=-1;
        resume=false;
        if(returnToBar){
            bar=true;
            show(now);
        }else hide();
        return to;
    }
}
