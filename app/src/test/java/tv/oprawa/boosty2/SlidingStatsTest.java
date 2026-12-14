package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;

public class SlidingStatsTest {
    private final SlidingStats stats = new SlidingStats();

    private static String sample(int height, int buffer, int drops, int total, int waits, int waiting) {
        return "[1280,"+height+","+buffer+","+drops+","+total+","+waits+","+waiting+",0]";
    }

    private static String film(int drops, int total) {
        return sample(720, 130, drops, total, 0, 0);
    }

    @Test public void initialTotalsNeverCountAsRecentDrops() {
        assertEquals("",stats.update(film(200,1000),30000));
        String s=stats.update(film(200,1090),33000);
        assertTrue(s,s.contains("3 с") && s.contains("0%") && s.contains("≈30 кадр/с"));
        assertFalse(s,s.contains("480p"));
    }

    @Test public void irregularSamplesUseActualElapsedTimeAndTotalFrames() {
        stats.update(film(120,1000),100);
        stats.update(film(121,1020),1175);
        String s=stats.update(film(124,1080),3300);
        assertTrue(s,s.contains("3,2 с") && s.contains("5%") && s.contains("≈25 кадр/с"));
        assertTrue(s,s.endsWith("480p") && s.contains("↑"));
        assertEquals(2,s.split("\n").length);
    }

    @Test public void oldSlowSegmentLeavesWindowAndTenSecondBoundaryIsIncluded() {
        stats.update(film(0,0),0);
        stats.update(film(30,60),2000);
        for(int i=3;i<10;i++) stats.update(film(30,30*i),i*1000L);
        String s=stats.update(film(30,300),10000);
        assertTrue(s,s.contains("10 с") && s.contains("10%") && s.contains("480p"));
        s=stats.update(film(30,360),12000);
        assertTrue(s,s.contains("10 с") && s.contains("0%") && !s.contains("480p"));
    }

    @Test public void regularTvPollingReportsNineActualSecondsAndFractionalPercent() {
        String s="";
        for(int i=0;i<30;i++) s=stats.update(film(i,45*i),i*1500L);
        assertTrue(s,s.contains("9 с") && s.contains("2,2%") && s.contains("≈30 кадр/с"));
    }

    @Test public void existingWaitTimeAndCountsCannotCrossPlayerReplacement() {
        stats.update(sample(720,5,0,50,5,100),0);
        assertEquals("",stats.update(sample(720,5,1,80,2,100),1500));
        assertEquals("",stats.update(sample(720,5,1,110,2,80),3000));
        assertEquals("",stats.update(null,4500));
        assertEquals("",stats.update(sample(720,5,5,200,9,180),6000));
        assertEquals("",stats.update(film(5,201),-1));
    }

    @Test public void noFalseDiagnosisFromSmallSamplesOrAlreadyLowResolution() {
        stats.update(film(0,0),0);
        assertFalse(stats.update(film(25,30),1000).contains("480p"));
        assertFalse(stats.update(sample(720,100,50,100,0,0),4000).contains("480p"));
        assertEquals("",stats.update(sample(480,200,30,50,0,0),5000));
        assertFalse(stats.update(sample(480,200,60,150,0,0),9000).contains("480p"));
    }

    @Test public void networkHintNeedsBothRecentWaitingAndLowBuffer() {
        stats.update(sample(720,5,0,50,3,100),0);
        assertFalse(stats.update(sample(720,5,1,80,3,100),1500).contains("сеть"));
        assertTrue(stats.update(sample(720,2,1,80,4,100),3000).contains("сеть"));
        assertTrue(stats.update(sample(720,1,1,80,4,115),4500).contains("сеть"));
        assertFalse(stats.update(sample(720,120,1,110,5,120),6000).contains("сеть"));
    }

    @Test public void noNewFramesIsNotAnEstimateOfTheSourceFrameRate() {
        stats.update(film(0,0),0);
        stats.update(film(10,100),4000);
        String s=stats.update(film(10,100),5500);
        assertFalse(s,s.contains("кадр/с") || s.contains("480p"));
        s=stats.update(film(10,145),7000);
        assertTrue(s,s.contains("≈30 кадр/с") && s.contains("0%"));
    }

    @Test public void timelineChangesCounterDiscontinuitiesAndGapsRequireFreshSamples() {
        stats.update(film(50,1000),100);
        assertEquals("",stats.update(film(1,1),1500));
        assertEquals("",stats.update(film(0,90),3000));
        assertEquals("",stats.update(film(30,95),4500));
        assertEquals("",stats.update(film(30,200),3500));
        assertEquals("",stats.update(film(30,220),3500));
        assertEquals("",stats.update(film(31,300),15000));
        assertEquals("",stats.update(sample(1080,180,31,400,0,0),17000));
        stats.reset();
        assertEquals("",stats.update(film(31,600),20000));
    }

    @Test public void malformedAndUnavailableSamplesDoNotBecomeZeroLossOrText() {
        for (String raw:new String[]{null,"null","garbage","[1,2,3]","[1920,1080,200,10,5,0,0,0]",
                "[1920,1080,20,0,50,0,0,2]","[0,0,0,0,0,0,0,0]","[1,1,1,1,1,1,1,0,0]"}) {
            assertEquals("",stats.update(raw,0));
        }
        stats.update(sample(720,0,-1,-1,0,0),1000);
        String s=stats.update(sample(720,0,-1,-1,1,10),2500);
        assertTrue(s,s.contains("сеть"));
        assertFalse(s,s.contains("%") || s.contains("кадр/с"));
        stats.update(film(-1,20),4000);
        s=stats.update(film(-1,65),5500);
        assertTrue(s,s.contains("≈30 кадр/с") && !s.contains("%"));
    }

    @Test public void largeCumulativeCountersAndTinyLossAreNotRoundedToZero() {
        stats.update(film(1000000000,2000000000),Long.MAX_VALUE-10000);
        String s=stats.update(film(1000000001,2000002500),Long.MAX_VALUE);
        assertTrue(s,s.contains("<0,1%") && s.contains("≈250 кадр/с"));
    }
}
