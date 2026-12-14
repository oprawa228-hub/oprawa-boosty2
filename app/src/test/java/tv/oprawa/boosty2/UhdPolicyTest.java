package tv.oprawa.boosty2;

import static org.junit.Assert.*;
import org.junit.Test;

public class UhdPolicyTest {
    private static final String MODEL="Google TV Streamer";
    @Test public void streamer(){assertTrue(UhdPolicy.supported("kirkwood",MODEL,1920,1080,3840,2160));}
    @Test public void hdmi1080(){assertFalse(UhdPolicy.supported("kirkwood",MODEL,1920,1080,1920,1080));}
    @Test public void nativeWindow(){assertFalse(UhdPolicy.supported("kirkwood",MODEL,3840,2160,3840,2160));}
    @Test public void differentDevice(){assertFalse(UhdPolicy.supported("other",MODEL,1920,1080,3840,2160));}
    @Test public void smallWindow(){assertFalse(UhdPolicy.supported("kirkwood",MODEL,1280,720,3840,2160));}
}