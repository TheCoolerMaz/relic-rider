package relicrider;

import static org.junit.Assert.*;

import org.junit.Test;

public class MotionAccumulatorTest {
    /** The bug: ~16 events per frame from a 1000 Hz mouse; the frame must see all of them. */
    @Test public void everyEventInAFrameCounts() {
        MotionAccumulator m = new MotionAccumulator();
        m.position(100, 50);
        for (int i = 1; i <= 16; i++) m.position(100 + 2 * i, 50 - i);   // 16 events in one frame
        assertEquals(32f, m.takeX(), 1e-6f);
        assertEquals(-16f, m.takeY(), 1e-6f);
        assertEquals("taken means zeroed", 0f, m.takeX(), 1e-6f);
    }

    @Test public void motionCarriesAcrossFramesWithoutLoss() {
        MotionAccumulator m = new MotionAccumulator();
        m.position(0, 0);
        float total = 0;
        for (int frame = 0; frame < 10; frame++) {
            for (int i = 0; i < 16; i++) m.position(frame * 16 + i + 1, 0);
            total += m.takeX();
        }
        assertEquals(160f, total, 1e-4f);
    }

    @Test public void restartDropsTheJumpFromGrabbing() {
        MotionAccumulator m = new MotionAccumulator();
        m.position(10, 10);
        m.restart();
        m.position(640, 360);   // the cursor jumps to the window centre when grabbed
        m.position(645, 360);
        assertEquals(5f, m.takeX(), 1e-6f);
    }

    @Test public void browserMovementAddsUp() {
        MotionAccumulator m = new MotionAccumulator();
        for (int i = 0; i < 16; i++) m.movement(3, -1);
        assertEquals(48f, m.takeX(), 1e-6f);
        assertEquals(-16f, m.takeY(), 1e-6f);
    }
}
