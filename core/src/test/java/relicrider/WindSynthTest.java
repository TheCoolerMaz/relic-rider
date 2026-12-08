package relicrider;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * The effects mix, measured offline. Before 2026-12-07 the wind ran at -1 LUFS at cruise and
 * clipped (+5 dBFS), 19 dB over the gun (-20 LUFS) and booms (-22); the designer called it
 * "excessively loud". With windDb -24 (ffmpeg ebur128 on the same renders): cruise wind -25 LUFS,
 * a dogfight at cruise -19 LUFS with peaks at -1.4 dBFS. These tests hold the same relations by RMS.
 */
public class WindSynthTest {
    private static final float CRUISE = 320f;   // m/s at the designer's maxThrust 400

    interface Events { void at(WindSynth w, int chunk); }

    private static float[] render(float speed, float windDb, float volume, float secs, Events ev) {
        WindSynth w = new WindSynth();
        w.speed = speed;
        w.windGain = Mix.fromDb(windDb);
        w.volume = volume;
        int chunks = (int) (secs * WindSynth.RATE / WindSynth.CHUNK);
        float[] out = new float[chunks * WindSynth.CHUNK], buf = new float[WindSynth.CHUNK];
        for (int c = 0; c < chunks; c++) {
            ev.at(w, c);
            w.fill(buf);
            System.arraycopy(buf, 0, out, c * buf.length, buf.length);
        }
        return out;
    }

    /** RMS in dBFS, skipping the first half second (the wind's gain rising from 0). */
    private static float rmsDb(float[] s) {
        double sum = 0;
        int from = WindSynth.RATE / 2;
        for (int i = from; i < s.length; i++) sum += s[i] * s[i];
        return 10f * (float) Math.log10(sum / (s.length - from));
    }

    private static float peak(float[] s) {
        float p = 0;
        for (float v : s) p = Math.max(p, Math.abs(v));
        return p;
    }

    private static final Events GUN = (w, c) -> { if (c % 4 == 0) w.fire(); };   // ~11 rounds/s, the held trigger
    private static final Events BOOMS = (w, c) -> { if (c % 86 == 0) w.boom(1f); };

    @Test public void cruiseWindSitsUnderTheGunAndTheBoomsAndNeverClips() {
        float db = new Tunables().windDb;
        float[] wind = render(CRUISE, db, 1f, 6, (w, c) -> {});
        float windRms = rmsDb(wind), gun = rmsDb(render(0, db, 1f, 6, GUN)), booms = rmsDb(render(0, db, 1f, 6, BOOMS));
        assertTrue("wind " + windRms + " dB at least 4 dB under the held gun " + gun, windRms < gun - 4f);
        assertTrue("wind " + windRms + " dB under the booms " + booms, windRms < booms);
        assertTrue("wind still heard: " + windRms + " dB", windRms > -40f);
        assertTrue("wind peaks well under full scale", peak(wind) < 0.3f);
        float[] old = render(CRUISE, 0f, 1f, 6, (w, c) -> {});
        assertTrue("at 0 dB the wind drove the stream into the limiter (it used to clip)", peak(old) > WindSynth.KNEE);
    }

    @Test public void aDogfightAtCruiseLeavesHeadroom() {
        float[] fight = render(CRUISE, new Tunables().windDb, 1f, 12, (w, c) -> {
            if ((c / 43) % 2 == 0) GUN.at(w, c);
            if (c % 120 == 60) w.boom(1f);   // the loudest boom (a kill up close, the player's own crash)
            if (c % 200 == 100) w.whoosh(0.8f);
        });
        int knee = 0;
        for (float v : fight) if (Math.abs(v) > WindSynth.KNEE) knee++;
        assertTrue("never at full scale: " + peak(fight), peak(fight) < 1f);
        assertTrue("the soft knee only catches the odd peak: " + knee, knee < fight.length / 1000);
    }

    @Test public void theLimiterIsUnityBelowTheKneeAndNeverReachesFullScale() {
        assertEquals(0.5f, WindSynth.limit(0.5f), 0f);
        assertEquals(-0.7f, WindSynth.limit(-0.7f), 0f);
        float prev = 0.7f;
        for (float x = 0.71f; x < 4f; x += 0.01f) {
            float y = WindSynth.limit(x);
            assertTrue("rising and under 1 at " + x, y >= prev && y < 1f);
            assertEquals(-y, WindSynth.limit(-x), 0f);
            prev = y;
        }
    }

    @Test public void theVolumeScalesTheWholeStream() {
        float db = new Tunables().windDb;
        Events all = (w, c) -> { GUN.at(w, c); if (c % 86 == 0) w.boom(1f); };
        float full = rmsDb(render(CRUISE, db, 1f, 4, all));
        float half = rmsDb(render(CRUISE, db, Mix.gain(5), 4, all));
        assertEquals("half way on the slider is -18 dB", full + Mix.db(5), half, 0.1f);
        assertEquals("off is silence", 0f, peak(render(CRUISE, db, 0f, 2, all)), 0f);
    }

    @Test public void aVolumeChangeGlidesInsteadOfStepping() {
        WindSynth w = new WindSynth();
        w.speed = CRUISE;
        float[] buf = new float[WindSynth.CHUNK];
        for (int i = 0; i < 40; i++) w.fill(buf);
        w.volume = 0f;
        w.fill(buf);
        float first = 0, last = 0;
        for (int i = 0; i < 64; i++) first = Math.max(first, Math.abs(buf[i]));
        for (int i = buf.length - 64; i < buf.length; i++) last = Math.max(last, Math.abs(buf[i]));
        assertTrue("still sounding right after the change", first > 0f);
        assertTrue("fading", last < first);
    }
}
