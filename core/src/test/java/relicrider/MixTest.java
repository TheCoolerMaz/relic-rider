package relicrider;

import static org.junit.Assert.*;

import org.junit.Test;

public class MixTest {
    /** Loudness is heard in dB: a linear slider is all at the top, so steps are cubic (audio-design). */
    @Test public void slidersAreCubicSoTheMiddleSoundsLikeTheMiddle() {
        assertEquals("off is silence", 0f, Mix.gain(0), 0f);
        assertEquals("full is unity", 1f, Mix.gain(Mix.STEPS), 0f);
        assertEquals("half way is -18 dB", -18.06f, Mix.db(5), 0.01f);
        assertEquals("the first step is -60 dB", -60f, Mix.db(1), 0.01f);
        for (int s = 2; s <= Mix.STEPS; s++)
            assertTrue("every step is louder than the last", Mix.db(s) > Mix.db(s - 1));
        assertEquals("out of range clamps", 1f, Mix.gain(99), 0f);
    }

    @Test public void masterScalesMusicAndEffectsAlike() {
        Mix m = new Mix();
        assertEquals(1f, m.effectsGain(), 0f);
        assertEquals(1f, m.musicGain(), 0f);
        m.master = 5;
        m.music = 0;
        assertEquals(Mix.gain(5), m.effectsGain(), 1e-7f);
        assertEquals("music off", 0f, m.musicGain(), 0f);
        m.master = 0;
        assertEquals("master off silences everything", 0f, m.effectsGain(), 0f);
    }
}
