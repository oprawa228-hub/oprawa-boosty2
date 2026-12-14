package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;
import static tv.oprawa.boosty2.PlaybackPolicy.*;

/** Synthetic, in-memory choices only. No HTTP requests, account or media needed. */
public class PlaybackPolicyTest {
    private static final String FIXTURE = "https://edge.okcdn.ru/fixture/";

    private static PlaybackPolicy policy(String... types) {
        PlaybackPolicy p = new PlaybackPolicy();
        for (String type : types) p.add(type, FIXTURE + type);
        return p;
    }

    @Test public void acceptsOnlyAllowlistedHostsAndTheirSubdomains() {
        for (String host : new String[]{"okcdn.ru", "v2.edge.mycdn.me", "MIXED.VKUSER.NET",
                "media.vk-cdn.net", "vkvideo.ru", "boostycdn.com", "video.boosty.to",
                "videos.boosty.to", "okcdn.me", "mycdn.ru"}) {
            assertTrue(host, trustedHost(host));
            assertTrue(host, trusted("https://" + host + ":443/fixture?mode=test"));
        }
        for (String host : new String[]{null, "", "boosty.to", "fakemycdn.me", "evilokcdn.ru",
                "okcdn.ru.other.invalid", "127.0.0.1", "localhost", "video.boosty.to.other.invalid",
                "x".repeat(250) + ".okcdn.ru"}) {
            assertFalse(host, trustedHost(host));
        }
    }

    @Test public void rejectsWrongTransportAmbiguousHostsCredentialsFragmentsAndOversizedInput() {
        for (String invalid : new String[]{null, "", "not a URL", "http://okcdn.ru/fixture",
                "//okcdn.ru/fixture", "file:///fixture", "content://okcdn.ru/fixture",
                "https://127.0.0.1/", "https://[::1]/", "https://okcdn.ru:80/",
                "https://okcdn.ru:8443/", "https://other.invalid@okcdn.ru/",
                "https://okcdn.ru@other.invalid/", "https://@okcdn.ru/",
                "https://okcdn.ru.other.invalid/", "https://wrongokcdn.ru/",
                "https://okcdn.ru\\@other.invalid/", "https://wrong..okcdn.ru/",
                "https://okcdn.ru%2eother.invalid/", "https://okcdn.ru/%invalid",
                "https://okcdn.ru/#", "https://okcdn.ru/#fixture", FIXTURE+"\n"}) {
            assertFalse(invalid, trusted(invalid));
        }
        String boundary = FIXTURE + "x".repeat(12_288 - FIXTURE.length());
        assertTrue(trusted(boundary));
        assertFalse(trusted(boundary + "x"));
    }

    @Test public void mapsQualityAliasesWithoutReplacingAnEarlierValidSource() {
        String[][] aliases = {{"hls","ondemand_hls"}, {"dash","dash_uni","dash_sep","ondemand_dash"},
                {"tiny","mobile"}, {"lowest"}, {"low"}, {"medium","sd"}, {"high","hd"},
                {"full","fullhd","full_hd"}};
        int[] heights = {HLS, DASH, 144, 240, 360, 480, 720, 1080};
        for (int i=0; i<aliases.length; i++) {
            for (String type : aliases[i]) {
                PlaybackPolicy p = policy(type);
                assertEquals(type, FIXTURE + type, p.sources.get(heights[i]));
                assertEquals(type, heights[i] < 0, p.adaptive());
            }
        }
        PlaybackPolicy p = new PlaybackPolicy();
        p.add("high", "https://other.invalid/");
        p.add("high", FIXTURE + "first");
        p.add("hd", FIXTURE + "second");
        assertEquals(FIXTURE + "first", p.sources.get(720));
    }

    @Test public void missingUnknownAndUntrustedSourcesRemainUnplayable() {
        PlaybackPolicy p = new PlaybackPolicy();
        p.add("dash", null);
        p.add("hd", "");
        p.add("hls", "http://okcdn.ru/fixture");
        p.add("unknown", FIXTURE);
        p.add("", FIXTURE);
        p.add(null, FIXTURE);
        assertTrue(p.sources.isEmpty());
        assertFalse(p.adaptive());
        assertEquals(AUTO,p.choose(AUTO,AUTO));
    }

    @Test public void exactTrackWinsOtherwisePreferAdaptiveAndExcludeFailedChoice() {
        PlaybackPolicy p = policy("dash", "hls", "medium", "high", "full");
        assertEquals(HLS, p.choose(AUTO,AUTO));
        assertEquals(DASH,p.choose(AUTO,HLS));
        assertEquals(HLS, p.choose(AUTO,DASH));
        assertEquals(480,p.choose(480,HLS));
        assertEquals(1080,p.choose(1080,AUTO));
        assertEquals(HLS,p.choose(720,720));
        assertEquals(DASH,p.choose(360,HLS));
        assertEquals(720,policy("hls","high").choose(AUTO,HLS));
        assertEquals(AUTO,policy("dash").choose(AUTO,DASH));
    }

    @Test public void fixedTracksUseBestAvailableAtOrBelowCapOrLowestIfAllExceedIt() {
        PlaybackPolicy p = policy("full", "low", "high", "mobile");
        assertEquals(720,p.choose(AUTO,AUTO));
        assertEquals(360,p.choose(480,AUTO));
        assertEquals(360,p.choose(AUTO,720));
        assertEquals(144,p.choose(360,360));
        assertEquals(144,p.choose(120,AUTO));
        assertEquals(1080,p.choose(2160,AUTO));
        assertEquals(AUTO,policy("high").choose(AUTO,720));
    }

    @Test public void remoteSeekAcceleratesAtCinemaHoldThresholdsInEitherDirection() {
        long[] holds = {Long.MIN_VALUE,0,1299,1300,2399,2400,3999,4000,Long.MAX_VALUE};
        long[] steps = {10_000,10_000,10_000,20_000,20_000,30_000,30_000,60_000,60_000};
        for (int direction : new int[]{-1,1}) {
            for (int i=0; i<holds.length; i++) {
                assertEquals("held ms " + holds[i],120_000L + direction*steps[i],
                        target(120_000,240_000,direction,holds[i]));
            }
        }
        assertEquals(120_000,target(120_000,240_000,0,4000));
    }

    @Test public void seekDoesNotOverflowWithExtremePositionsOrDirections() {
        assertEquals(10_000_060_000L,target(10_000_000_000L,10_000_100_000L,1,4000));
        assertEquals(Long.MAX_VALUE-1000,target(Long.MAX_VALUE-2000,Long.MAX_VALUE,1,4000));
        assertEquals(99_000,target(Long.MAX_VALUE,100_000,Integer.MAX_VALUE,4000));
        assertEquals(0,target(Long.MIN_VALUE,100_000,Integer.MIN_VALUE,4000));
        assertEquals(60_000,target(120_000,240_000,Integer.MIN_VALUE,4000));
    }

    @Test public void seekClampsAtStartAndOneSecondBeforeEnd() {
        assertEquals(0,target(9_000,100_000,-1,0));
        assertEquals(99_000,target(98_000,100_000,1,0));
        assertEquals(1,target(0,1001,1,0));
        for (long duration : new long[]{1000,999,0,-1,Long.MIN_VALUE+1,Long.MIN_VALUE}) {
            assertEquals("duration " + duration,0,target(0,duration,1,0));
        }
    }

    @Test public void reductionNeedsTimeFramesAndStrictlyMoreThanTenPercentOfAllFrames() {
        assertFalse(shouldReduce(5999,60,12));
        assertFalse(shouldReduce(6000,59,12));
        assertFalse(shouldReduce(6000,60,11));
        assertTrue(shouldReduce(6000,60,12));
        assertFalse(shouldReduce(6000,108,12));
        assertTrue(shouldReduce(6000,107,12));
        assertFalse(shouldReduce(6000,109,12));
        assertFalse(shouldReduce(Long.MAX_VALUE,Integer.MAX_VALUE,12));
        assertTrue(shouldReduce(Long.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE));
    }
}
