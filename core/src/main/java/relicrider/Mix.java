package relicrider;

/**
 * The player's volume sliders: master, music and effects, each 0..{@link #STEPS} (10% a step).
 * A step s plays at (s/STEPS)^3 linear gain, i.e. 60 log10(s/STEPS) dB, so the slider's middle
 * sounds like the middle (half way is -18 dB, the first step -60 dB) and 0 is silence. The sound
 * levels under the sliders (the wind bed's {@code windDb}) are tunables, not here.
 */
public final class Mix {
    public static final int STEPS = 10;
    public int master = STEPS, music = STEPS, effects = STEPS;

    /** Linear gain of one slider step. */
    public static float gain(int step) {
        float s = Math.max(0, Math.min(STEPS, step)) / (float) STEPS;
        return s * s * s;
    }

    /** A slider step in dB (negative infinity at 0). */
    public static float db(int step) { return 20f * (float) Math.log10(gain(step)); }

    /** Linear gain for everything the effects stream plays. */
    public float effectsGain() { return gain(master) * gain(effects); }

    /** Linear gain for music: set it on every Music stream (Music.setVolume) and again when a slider moves. */
    public float musicGain() { return gain(master) * gain(music); }

    /** A step as the menu shows it: "Off", "10%" ... "100%". */
    public static String label(int step) { return step <= 0 ? "Off" : step * (100 / STEPS) + "%"; }

    /** Linear gain of a level in dB. */
    public static float fromDb(float db) { return (float) Math.pow(10.0, db / 20.0); }
}
