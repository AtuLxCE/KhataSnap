package np.paisaledger;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TabMotionTest {
    @Test public void springStartsAndSettlesExactly() {
        assertEquals(0f, TabMotion.spring(0f), 0f);
        assertEquals(1f, TabMotion.spring(1f), 0f);
        for (int frame = 0; frame <= 100; frame++) {
            float value = TabMotion.spring(frame / 100f);
            assertTrue(value >= 0f && value < 1.1f);
        }
    }

    @Test public void dockScrubClampsToVisibleTabs() {
        assertEquals(0f, TabMotion.position(-300f, 5f, 100f, 4), 0f);
        assertEquals(3f, TabMotion.position(800f, 5f, 100f, 4), 0f);
        assertEquals(2f, TabMotion.position(255f, 5f, 100f, 4), 0f);
        assertEquals(0f, TabMotion.position(5f, 5f, 0f, 4), 0f);
    }

    @Test public void pagesStayAdjacentInBothDirections() {
        for (float distance : new float[]{1080f, -1080f}) {
            for (int frame = 0; frame <= 100; frame++) {
                float progress = frame / 100f;
                assertEquals(distance, TabMotion.incoming(distance, progress)
                    - TabMotion.outgoing(distance, progress), .001f);
            }
            assertEquals(distance, TabMotion.incoming(distance, 0f), 0f);
            assertEquals(0f, TabMotion.incoming(distance, 1f), 0f);
            assertEquals(-distance, TabMotion.outgoing(distance, 1f), 0f);
        }
    }
}
