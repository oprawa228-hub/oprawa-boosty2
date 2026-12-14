package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;
import static tv.oprawa.boosty2.PlayerControls.Action.*;

public class PlayerControlsTest {
    private final PlayerControls controls = new PlayerControls();

    @Test public void toolbarStartsAtPlayAndStopsAtBothEnds() {
        controls.move(-1,0);
        assertFalse(controls.visible());
        controls.show(10);
        assertEquals(PLAY,controls.focus());
        for (PlayerControls.Action expected : new PlayerControls.Action[]{FAVORITE,INFO,AUTHOR,NIGHT,NIGHT}) {
            controls.move(-1,20);
            assertEquals(expected,controls.focus());
        }
        for (PlayerControls.Action expected : new PlayerControls.Action[]{AUTHOR,INFO,FAVORITE,PLAY,QUALITY,SPEED,SETTINGS,SETTINGS}) {
            controls.move(1,30);
            assertEquals(expected,controls.focus());
        }
        controls.hide();
        controls.show(40);
        assertEquals(PLAY,controls.focus());
    }

    @Test public void movementRenewsTimeoutAndOnlyActivePlaybackCanHideBar() {
        controls.show(0);
        controls.move(1,1000);
        controls.expire(4499,true,false);
        assertTrue(controls.visible());
        controls.expire(4500,false,false);
        assertTrue(controls.visible());
        controls.expire(4500,true,true);
        assertTrue(controls.visible());
        controls.expire(4500,true,false);
        assertFalse(controls.visible());
    }

    @Test public void invalidDurationLeavesBarAloneAndPreviewStaysInsideVideo() {
        controls.show(0);
        for (long length : new long[]{Long.MIN_VALUE,0,1000})
            assertFalse(controls.begin(0,length,true));
        assertTrue(controls.visible());
        assertFalse(controls.seeking());
        assertTrue(controls.begin(Long.MIN_VALUE,50_000,false));
        assertEquals(0,controls.target());
        controls.step(1,4000);
        assertEquals(49_000,controls.target());
        controls.step(-1,4000);
        assertEquals(0,controls.target());
        controls.finish(false,false,100);
        assertTrue(controls.begin(Long.MAX_VALUE,50_000,false));
        assertEquals(49_000,controls.target());
    }

    @Test public void cancellingReturnsToSameButtonAndKeepsOriginalPlaybackIntent() {
        for (boolean playing : new boolean[]{true,false}) {
            controls.show(0);
            controls.move(1,10);
            assertTrue(controls.begin(5_000,90_000,playing));
            controls.step(1,0);
            controls.show(20);
            controls.move(-1,30);
            assertFalse(controls.visible());
            assertEquals(playing,controls.resumePlayback());
            assertEquals(-1,controls.finish(false,true,4000));
            assertFalse(controls.resumePlayback());
            assertFalse(controls.seeking());
            assertEquals(-1,controls.finish(true,false,4001));
            assertEquals(QUALITY,controls.focus());
            controls.expire(4001,true,false);
            assertTrue(controls.visible());
            controls.hide();
        }
    }

    @Test public void repeatedBeginCannotReplacePausedPreviewAndCommitIsConsumedOnce() {
        assertTrue(controls.begin(10_000,120_000,false));
        controls.step(1,0);
        assertFalse(controls.begin(0,2000,true));
        assertFalse(controls.resumePlayback());
        controls.step(1,1300);
        assertEquals(40_000,controls.finish(true,false,100));
        controls.step(-1,0);
        assertEquals(-1,controls.target());
        assertEquals(-1,controls.finish(true,true,101));
        assertFalse(controls.visible());
    }
}
