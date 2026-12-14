package tv.oprawa.boosty2;

import java.net.URI;
import java.util.TreeMap;

/** Selection and transport limits for one video. The caller owns the short-lived instances. */
final class PlaybackPolicy {
    static final int HLS=-2, DASH=-1, AUTO=0;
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
    int choose(int quality,int exclude){
        if(quality>0&&quality!=exclude&&sources.containsKey(quality))return quality;
        if(exclude!=HLS&&sources.containsKey(HLS))return HLS;
        if(exclude!=DASH&&sources.containsKey(DASH))return DASH;
        int choice=0;
        for(int h:sources.keySet()){
            if(h<=0||h==exclude)continue;
            if(choice==0||h<=(quality==0?720:quality))choice=h;
        }
        return choice;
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
