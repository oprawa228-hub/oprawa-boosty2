package tv.oprawa.boosty2;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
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
        assertEquals(1080,p.choose(AUTO,AUTO));
        assertEquals(360,p.choose(480,AUTO));
        assertEquals(360,p.choose(AUTO,720));
        assertEquals(144,p.choose(360,360));
        assertEquals(144,p.choose(120,AUTO));
        assertEquals(1080,p.choose(2160,AUTO));
        assertEquals(AUTO,policy("high").choose(AUTO,720));
    }

    @Test public void autoStartsAtFullHdAndShowsOnlyRealDistinctLevels() {
        PlaybackPolicy p=policy("full","high","low","hls");
        assertEquals(1080,p.limit(AUTO));
        assertEquals(HLS,p.choose(AUTO,0));
        assertEquals(Arrays.asList(0,1080,720,480,360),
                p.levels(Arrays.asList(480,720,480,-1,0,2160)));
        assertEquals(Collections.singletonList(AUTO),policy("dash").levels(Collections.emptyList()));
        assertEquals("Авто",qualityLabel(AUTO));
        assertEquals("1080p",qualityLabel(1080));
        assertEquals("480p",qualityLabel(480));
    }

    @Test public void autoMovesOneAvailableStepAndRetriesCannotUndoTheLimit() {
        PlaybackPolicy p=policy("full","high","medium","hls","dash");
        assertEquals(HLS,p.reduce(AUTO,HLS,1080,Arrays.asList(1080,720,480)));
        assertEquals(720,p.limit(AUTO));
        assertEquals(DASH,p.retry(AUTO,HLS,1080));
        assertEquals(720,p.limit(AUTO));
        assertEquals(0,p.reduce(AUTO,DASH,1080,Arrays.asList(1080,720,480)));
        assertEquals(DASH,p.reduce(AUTO,DASH,720,Arrays.asList(1080,720,480)));
        assertEquals(480,p.limit(AUTO));
        assertEquals(0,p.reduce(AUTO,DASH,480,Arrays.asList(480,360)));
        assertEquals(480,p.limit(AUTO));
        assertEquals(1080,p.choose(1080,0));
        assertEquals(1080,p.limit(1080));
    }

    @Test public void fixedSourcesSkipMissingLevelsAndNeverInventAReplacement() {
        PlaybackPolicy p=policy("full","high","medium");
        assertEquals(720,p.reduce(AUTO,1080,1080,Collections.emptyList()));
        assertEquals(480,p.reduce(AUTO,720,720,Collections.emptyList()));
        assertEquals(480,p.retry(AUTO,480,480));
        assertEquals(480,p.choose(AUTO,0));
        assertEquals(480,policy("full","medium").reduce(AUTO,1080,1080,Collections.emptyList()));
        assertEquals(0,policy("full").reduce(AUTO,1080,1080,Collections.emptyList()));
        assertEquals(720,policy("dash","high").reduce(AUTO,DASH,1080,Arrays.asList(1080,480)));
    }

    @Test public void automaticRecoveryDoesNotRaiseResolutionAfterAnError() {
        PlaybackPolicy p=policy("hls","full","high","medium");
        assertEquals(720,p.retry(AUTO,HLS,720));
        assertEquals(HLS,p.retry(AUTO,720,0));
        assertEquals(720,p.limit(AUTO));
        assertEquals(720,p.choose(AUTO,HLS));
        PlaybackPolicy fixed=policy("full","high");
        assertEquals(720,fixed.retry(AUTO,1080,1080));
        assertEquals(720,fixed.retry(AUTO,720,720));
        assertEquals(720,fixed.choose(AUTO,0));
    }

    @Test public void sustainedDropsAreRequiredAndHealthyWindowsResetTheStreak() {
        DropWindow d=new DropWindow();
        assertFalse(d.sample(0,0,0));
        assertFalse(d.sample(6400,100,20));
        assertFalse(d.sample(6500,100,20));
        assertFalse(d.sample(13000,200,21));
        assertFalse(d.sample(19500,300,41));
        assertTrue(d.sample(26000,400,61));
        assertFalse(d.sample(32500,500,81));
        d.reset();
        assertFalse(d.sample(39000,600,101));
        assertFalse(d.sample(45500,700,121));
        assertFalse(d.sample(52000,10,0));
        assertFalse(d.sample(58500,110,20));
        assertFalse(d.sample(95000,810,220));
    }

    @Test public void manualSelectionIsImmuneToAutomaticCuts() {
        PlaybackPolicy p=policy("full","high","medium","hls");
        assertEquals(0,p.reduce(1080,1080,1080,Arrays.asList(1080,720,480)));
        assertEquals(1080,p.limit(1080));
        assertEquals(1080,p.choose(1080,0));
        assertEquals(480,p.choose(480,0));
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
