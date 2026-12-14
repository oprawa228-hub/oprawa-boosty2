package tv.oprawa.boosty2;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

/** Selection and transport limits for one video. The caller owns the short-lived instances. */
final class PlaybackPolicy {
    static final int HLS=-2, DASH=-1, AUTO=0;
    private static final int MAX_AUTO=1080;
    private int autoLimit=MAX_AUTO;
    private static final String[] CDNS={"okcdn.ru","mycdn.me","vkuser.net","vk-cdn.net","vkvideo.ru",
            "boostycdn.com","videos.boosty.to","video.boosty.to","okcdn.me","mycdn.ru"};
    final TreeMap<Integer,String> sources=new TreeMap<>();

    static boolean trustedHost(String host){
        if(host==null||host.length()>253)return false;
        String name=host.toLowerCase(java.util.Locale.ROOT);
        for(String domain:CDNS)
            if(name.equals(domain)||name.endsWith("."+domain))return true;
        return false;
    }
    static boolean trusted(String address){
        if(address==null||address.length()>12288)return false;
        try{
            URI u=URI.create(address);
            return "https".equals(u.getScheme())&&u.getRawUserInfo()==null&&u.getRawFragment()==null
                    &&(u.getPort()==-1||u.getPort()==443)&&trustedHost(u.getHost());
        }catch(IllegalArgumentException ex){return false;}
    }
    void add(String type,String url){
        if(type==null)return;
        int kind=switch(type){
            case "hls","ondemand_hls" -> HLS;
            case "dash","dash_uni","dash_sep","ondemand_dash" -> DASH;
            case "tiny","mobile" -> 144;
            case "lowest" -> 240;
            case "low" -> 360;
            case "medium","sd" -> 480;
            case "high","hd" -> 720;
            case "full","fullhd","full_hd" -> 1080;
            default -> 0;
        };
        if(kind!=0&&trusted(url))sources.putIfAbsent(kind,url);
    }
    boolean adaptive(){return sources.containsKey(HLS)||sources.containsKey(DASH);}
    int limit(int quality){return quality==AUTO?autoLimit:quality;}
    static String qualityLabel(int height){return height==AUTO?"Авто":height+"p";}
    List<Integer> levels(Iterable<Integer> tracks){
        TreeSet<Integer> available=new TreeSet<>(Collections.reverseOrder());
        for(int h:sources.keySet())if(h>0)available.add(h);
        for(int h:tracks)if(h>0&&h<=MAX_AUTO)available.add(h);
        List<Integer> result=new ArrayList<>();
        result.add(AUTO);
        result.addAll(available);
        return result;
    }

    int choose(int quality,int exclude){
        int max=limit(quality);
        if(exclude>0)max=Math.min(max,exclude);
        if(quality>0&&quality<=max&&quality!=exclude&&sources.containsKey(quality))return quality;
        if(exclude!=HLS&&sources.containsKey(HLS))return HLS;
        if(exclude!=DASH&&sources.containsKey(DASH))return DASH;
        int choice=0;
        for(int h:sources.keySet()){
            if(h<=0||h==exclude)continue;
            if(h<=max)choice=h;
            else if(choice==0&&quality>0&&exclude==0)choice=h;
        }
        return choice;
    }

    // A replacement may be a different protocol, but must keep the session ceiling.
    // Neither recovery nor decoder pressure changes the user's stored preference.
    int retry(int quality,int source,int currentHeight){
        if(quality==AUTO){
            int height=source>0?source:currentHeight;
            if(height>0)autoLimit=Math.min(autoLimit,height);
        }
        int other=choose(quality,source);
        if(other>0&&quality==AUTO)autoLimit=Math.min(autoLimit,other);
        return other==0?source:other;
    }

    // Return the same manifest to update its cap in place, a fixed track for a
    // position-preserving reload, or zero when no useful lower tier exists.
    int reduce(int quality,int source,int height,Iterable<Integer> tracks){
        if(quality!=AUTO||height<=480||height>autoLimit)return 0;
        int next=height>720?720:480;
        int adaptiveHeight=0, fixed=0;
        if(source<0)for(int h:tracks)if(h<=next&&h>=480)adaptiveHeight=Math.max(adaptiveHeight,h);
        for(int h:sources.keySet())if(h<=next&&h>=480&&h!=source)fixed=Math.max(fixed,h);
        if(adaptiveHeight==0&&fixed==0)return 0;
        autoLimit=Math.max(adaptiveHeight,fixed);
        return adaptiveHeight>=fixed?source:fixed;
    }

    /** Two separate bad intervals. A stall, a reset or a format change starts afresh. */
    static final class DropWindow {
        private long baseline=-1;
        private int rendered,dropped;
        private boolean previousBad;

        void reset(){baseline=-1;previousBad=false;}
        boolean due(long now){return baseline<0||now<baseline||now-baseline>=6500;}
        boolean sample(long now,int shown,int missed){
            if(!due(now))return false;
            boolean bad=baseline>=0&&now>=baseline&&now-baseline<=13_000&&
                    shown>=rendered&&missed>=dropped&&shouldReduce(now-baseline,shown-rendered,missed-dropped);
            baseline=now;rendered=shown;dropped=missed;
            boolean cut=bad&&previousBad;
            previousBad=bad&&!cut;
            return cut;
        }
    }

    static long target(long from,long duration,int direction,long heldMs){
        if(duration<=1000)return 0;
        long stepMs=heldMs<1300?10_000:heldMs<2400?20_000:heldMs<4000?30_000:60_000;
        long offset=Integer.signum(direction)*stepMs;
        if(offset>0&&from>Long.MAX_VALUE-offset)return duration-1000;
        return Math.max(0,Math.min(duration-1000,Math.max(0,from)+offset));
    }
    static boolean shouldReduce(long elapsed,int rendered,int dropped){
        return elapsed>=6000 && rendered>=60 && dropped>=12 && (long)dropped*100>(rendered+(long)dropped)*10;
    }
}
