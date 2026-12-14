package tv.oprawa.boosty2;

final class UhdPolicy {
    static boolean supported(String device,String model,int width,int height,int outputWidth,int outputHeight){
        return "kirkwood".equals(device)&&"Google TV Streamer".equals(model)&&
                width==1920&&height==1080&&outputWidth==3840&&outputHeight==2160;
    }
}