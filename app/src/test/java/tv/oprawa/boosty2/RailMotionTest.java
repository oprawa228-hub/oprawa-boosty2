package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;

public class RailMotionTest {
    @Test public void menuFollowsContentWithoutCoveringFirstColumn() {
        for(float t : new float[]{0f, .05f, .44f, .8f, .6f, .2f, .95f, 1f, 0f}) {
            float left = 94f + RailMotion.shift(t);
            assertEquals(27f, left - (67f + 198f * t), .001f);
            assertTrue(left + 392f < 932f);
        }
        assertEquals(198f, RailMotion.shift(1), 0);
        assertEquals(0f, RailMotion.shift(0), 0);
    }
    @Test public void labelsFadeAfterStartAndAreReadableBeforeEnd() {
        assertEquals(0, RailMotion.labels(.1f), 0);
        assertEquals(.5f, RailMotion.labels(.47f), .001f);
        assertEquals(1, RailMotion.labels(.9f), 0);
        assertEquals(0, RailMotion.dim(0) >>> 24);
        assertEquals(71, RailMotion.dim(1) >>> 24);
    }
}
