package tv.oprawa.boosty2;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerHudTest {
    @Test public void acceptsOnlyCurrentNumericPlayerSample() {
        String raw = "[70, 7506, 1, 202, 0]";
        assertEquals(70, PlayerHud.position(raw));
        assertEquals(7506, PlayerHud.duration(raw));
        PlayerHud.Sample s = PlayerHud.Sample.parse(raw);
        assertNotNull(s);
        assertTrue(s.paused);
        assertFalse(s.seeking);
        assertEquals(202, s.buffered);
    }

    @Test public void handlesLiveAndBufferedTail() {
        assertEquals(0, PlayerHud.duration("[8,0,0,17,0]"));
        assertEquals(8, PlayerHud.position("[8,0,0,17,0]"));
        assertEquals(90, PlayerHud.Sample.parse("[89,90,0,92,1]").buffered);
        assertEquals(90, PlayerHud.position("[90,90,1,90,0]"));
    }

    @Test public void malformedPlayerDataNeverTurnsIntoHistoryOrScreenText() {
        for (String invalid : new String[]{null, "null", "[]", "false", "any text",
                "[0,1,2,3,4,5]", "[12,25,0,4,0]", "[25,10,1,40,0]", "[1,2,3,4,5]",
                "[-3,5,0,5,0]", "[3,-1,1,4,1]", "[4,5,0,4,2]", "[4,5,0,4,-1]",
                "[NaN,10,0,0,0]", "[0,2147483648,1,10,0]", "[0,\"secret\",1,10,0]"}) {
            assertEquals(-1, PlayerHud.position(invalid));
            assertEquals(-1, PlayerHud.duration(invalid));
        }
    }

    @Test public void timeFormatsAreStableAcrossMinuteAndHourBoundaries() {
        assertEquals("0:00", PlayerHud.clock(0));
        assertEquals("0:09", PlayerHud.clock(9));
        assertEquals("1:00", PlayerHud.clock(60));
        assertEquals("59:59", PlayerHud.clock(3599));
        assertEquals("1:00:00", PlayerHud.clock(3600));
        assertEquals("2:05:06", PlayerHud.clock(7506));
    }
}
