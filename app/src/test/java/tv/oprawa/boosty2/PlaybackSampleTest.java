package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSampleTest {
    @Test public void showsOnlyKnownMetrics() {
        String s = PlaybackSample.label("[1920,1080,127,11,330,3,21,0]");
        assertTrue(s.contains("1080"));
        assertTrue(s.contains("12,7"));
        assertTrue(s.contains("11/330"));
        assertTrue(s.contains("2,1"));
    }
    @Test public void unknownMetricsCannotBeMistakenForNoDrops() {
        String s = PlaybackSample.label("[1280,720,0,-1,-1,1,13,1]");
        assertTrue(s.contains("720"));
        assertTrue(s.contains("—"));
        assertFalse(s.contains("-1"));
    }
    @Test public void noArbitraryTextOrCorruptSamples() {
        for (String invalid : new String[]{null, "null", "[]","[300,720,20,99,10,0,0,0]",
            "[0,0,0,0,1,0,0,0]","[10,20,30,1,2,0,4,0,50]", "just text", "[500,720,800,0,42,0,-10,0]"}) {
            assertEquals("", PlaybackSample.label(invalid));
        }
    }
}
