package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;
import static tv.oprawa.boosty2.PlayerControls.Action.*;

public class PlayerControlsTest {
    private final PlayerControls controls = new PlayerControls();

    @Test public void liveStartsAtPlayAndStopsAtBothEnds() {
        PlayerControls live=new PlayerControls(true);
        live.show(0);
        assertEquals(PLAY,live.focus());
        for(PlayerControls.Action expected:new PlayerControls.Action[]{INFO,NIGHT,NIGHT}){
            live.move(-1,10);
            assertEquals(expected,live.focus());
        }
        for(PlayerControls.Action expected:new PlayerControls.Action[]{INFO,PLAY,QUALITY,SETTINGS,SETTINGS}){
            live.move(1,20);
            assertEquals(expected,live.focus());
        }
        live.move(-1,30);
        assertEquals(QUALITY,live.focus());
        live.move(-1,40);
        assertEquals(PLAY,live.focus());
    }

    @Test public void liveMenuKeepsFocusUntilToolbarCloses() {
        PlayerControls live=new PlayerControls(true);
        for(PlayerControls.Action action:new PlayerControls.Action[]{QUALITY,SETTINGS}){
            live.show(0);
            assertEquals(PLAY,live.focus());
            live.move(1,10);
            if(action==SETTINGS)live.move(1,20);
            live.expire(4000,true,true);
            assertTrue(live.visible());
            live.show(4100);
            assertEquals(action,live.focus());
            live.expire(7600,false,false);
            assertTrue(live.visible());
            live.expire(7600,true,false);
            assertFalse(live.visible());
            assertEquals(PLAY,live.focus());
        }
    }

    @Test public void liveRejectsTimelineEvenForFiniteSeekableWindows() {
        PlayerControls live=new PlayerControls(true);
        for(boolean playing:new boolean[]{false,true}){
            for(long length:new long[]{Long.MIN_VALUE,0,180_000,7_200_000}){
                assertFalse(live.begin(76_000,length,playing));
                live.step(1,5000);
                assertFalse(live.seeking());
                assertEquals(-1,live.target());
                assertFalse(live.resumePlayback());
                assertEquals(-1,live.finish(true,true,100));
                assertFalse(live.visible());
            }
        }
        live.show(200);
        live.move(1,201);
        assertFalse(live.begin(40_000,180_000,true));
        assertTrue(live.visible());
        assertEquals(QUALITY,live.focus());
        PlayerControls recording=new PlayerControls(false);
        assertTrue(recording.begin(40_000,180_000,true));
        assertEquals(40_000,recording.finish(true,false,300));
    }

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
