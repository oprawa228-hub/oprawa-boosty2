package tv.oprawa.boosty2;

/** Pure remote state. A timeline preview never talks to a decoder. */
final class PlayerControls {
    enum Action { NIGHT, AUTHOR, INFO, FAVORITE, PLAY, QUALITY, SPEED, SETTINGS }
    private static final Action[] ORDER=Action.values();
    private static final long TIMEOUT=3500;
    private Action focus=Action.PLAY;
    private boolean bar, resume;
    private long hideAt, preview=-1, duration;

    boolean seeking(){return preview>=0;}
    long target(){return preview;}
    boolean resumePlayback(){return seeking()&&resume;}
    boolean visible(){return bar;}
    Action focus(){return focus;}
    void show(long now){
        if(seeking())return;
        if(!bar)focus=Action.PLAY;
        bar=true;
        hideAt=now+TIMEOUT;
    }
    void hide(){
        bar=false;
        focus=Action.PLAY;
    }
    void expire(long now,boolean playing,boolean busy){
        if(bar&&playing&&!busy&&now>=hideAt)hide();
    }
    void move(int dir,long now){
        if(!bar)return;
        focus=ORDER[Math.max(0,Math.min(ORDER.length-1,focus.ordinal()+Integer.signum(dir)))];
        show(now);
    }
    boolean begin(long position,long length,boolean playing){
        if(length<=1000||seeking())return false;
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
