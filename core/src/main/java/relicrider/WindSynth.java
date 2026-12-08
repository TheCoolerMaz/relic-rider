package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;

/**
 * Low-passed noise whose loudness and brightness follow airspeed, plus the dogfight's sounds: a
 * short gun crack per round, a thump for a pursuer's round, a low boom for flak and explosions and
 * a rising whoosh for a ring boost. Pure maths (no Gdx.*), so tests render it and measure levels.
 * Levels: {@link #windGain} scales the wind bed alone (the {@code windDb} tunable), {@link #volume}
 * the whole stream (the player's master x effects sliders, {@link Mix}); both glide over ~50 ms,
 * so dragging a slider doesn't click.
 */
public final class WindSynth {
    static final int RATE = 22050, CHUNK = 512;
    private static final float GAIN_TIME = 0.09f;   // seconds for the wind's loudness to follow speed
    private static final float GAIN_K = 1f - (float) Math.exp(-1.0 / (RATE * GAIN_TIME));
    private static final float LEVEL_K = 1f - (float) Math.exp(-1.0 / (RATE * 0.05));

    public volatile float speed;
    /** Linear gain on the wind bed only. */
    public volatile float windGain = 1f;
    /** Linear gain on everything this stream plays. */
    public volatile float volume = 1f;

    private int pendingShots;
    private float pendingBoom, pendingEnemy, pendingWhoosh;

    /** One round leaving the gun. */
    public synchronized void fire() { pendingShots++; }

    /** A pursuer's round, 0..1 by distance: a dull thump, no crack, so it reads as someone else's gun. */
    public synchronized void enemyShot(float v) { pendingEnemy = Math.max(pendingEnemy, Math.min(1f, v)); }

    /** A boom, 0..1 (scaled by the caller for distance); overlapping booms keep the loudest. */
    public synchronized void boom(float v) { pendingBoom = Math.max(pendingBoom, Math.min(1f, v)); }

    /** A ring boost: a rising rush of air, 0..1. */
    public synchronized void whoosh(float v) { pendingWhoosh = Math.max(pendingWhoosh, Math.min(1f, v)); }

    private synchronized float takeEnemy() { float v = pendingEnemy; pendingEnemy = 0; return v; }
    private synchronized float takeWhoosh() { float v = pendingWhoosh; pendingWhoosh = 0; return v; }
    private synchronized int takeShots() { int n = pendingShots; pendingShots = 0; return n; }
    private synchronized float takeBoom() { float v = pendingBoom; pendingBoom = 0; return v; }

    private final RandomXS128 rng = new RandomXS128(1);   // audio-only
    private float lp1, lp2, gain, wind = -1f, level = -1f;
    private float crackEnv, crackDecay, crackLp, thumpEnv, thumpLp, boomEnv, boomLp1, boomLp2;
    private final float crackA = 1f - (float) Math.exp(-2 * Math.PI * 1800 / RATE);   // high-pass corner for the crack
    private final float thumpA = 1f - (float) Math.exp(-2 * Math.PI * 260 / RATE);
    private final float boomA = 1f - (float) Math.exp(-2 * Math.PI * 120 / RATE);
    private final float thumpDecay = (float) Math.exp(-1.0 / (RATE * 0.05));
    private final float boomDecay = (float) Math.exp(-1.0 / (RATE * 0.45));
    // Whoosh: band-passed noise whose band sweeps up ~600 Hz -> 4 kHz as it fades over ~0.3 s.
    private final float whooshDecay = (float) Math.exp(-1.0 / (RATE * 0.22));
    private float whooshEnv, whooshAge, wLo1, wLo2, wHi1, wHi2;

    static final float KNEE = 0.7f;

    /**
     * Unity below KNEE, then a shoulder (slope 1 at the knee) that never reaches full scale: a full boom on top of the
     * held gun used to hit the hard clamp at 1 (a square-topped crackle).
     */
    static float limit(float x) {
        float a = Math.abs(x);
        if (a <= KNEE) return x;
        float u = (a - KNEE) / (1f - KNEE), y = KNEE + (1f - KNEE) * u / (1f + u);
        return x < 0 ? -y : y;
    }

    /** Renders the next buf.length samples (call with CHUNK-sized buffers: events land per chunk). */
    public void fill(float[] buf) {
        // Each new round restarts the crack, its length varied a little so a held trigger
        // doesn't machine-gun one identical sample.
        if (takeShots() > 0) {
            crackEnv = 0.9f + rng.nextFloat() * 0.2f;
            crackDecay = (float) Math.exp(-1.0 / (RATE * (0.018f + rng.nextFloat() * 0.01f)));
            thumpEnv = crackEnv;
        }
        float enemy = takeEnemy();
        if (enemy > 0f) thumpEnv = Math.max(thumpEnv, enemy * (0.7f + rng.nextFloat() * 0.2f));
        float boom = takeBoom();
        if (boom > boomEnv) boomEnv = boom;
        float whoosh = takeWhoosh();
        if (whoosh > 0f) { whooshEnv = Math.max(whooshEnv, whoosh); whooshAge = 0f; }
        float wHz = 600f * (float) Math.pow(6.5, Math.min(1f, whooshAge / 0.3f));   // per chunk
        float wHiA = 1f - (float) Math.exp(-2 * Math.PI * wHz / RATE), wLoA = 1f - (float) Math.exp(-2 * Math.PI * wHz * 0.35f / RATE);
        whooshAge += (float) buf.length / RATE;
        float s = speed, windTarget = windGain, levelTarget = volume;
        if (wind < 0f) wind = windTarget;     // the first chunk starts at the set levels
        if (level < 0f) level = levelTarget;
        float targetGain = 0.5f * (float) Math.pow(MathUtils.clamp(s / 180f, 0f, 1f), 1.5);
        float cutoff = 200f + s * 30f;                                 // Hz
        float a = 1f - (float) Math.exp(-2 * Math.PI * cutoff / RATE);
        for (int i = 0; i < buf.length; i++) {
            gain += (targetGain - gain) * GAIN_K;   // per audio sample, fixed rate
            wind += (windTarget - wind) * LEVEL_K;
            level += (levelTarget - level) * LEVEL_K;
            float white = rng.nextFloat() * 2 - 1;
            lp1 += (white - lp1) * a;
            lp2 += (lp1 - lp2) * a;
            float out = lp2 * gain * 2.5f * wind;
            if (crackEnv > 1e-4f || thumpEnv > 1e-4f) {
                crackLp += (white - crackLp) * crackA;
                thumpLp += (white - thumpLp) * thumpA;
                out += (white - crackLp) * crackEnv * 0.35f + thumpLp * thumpEnv * 1.2f;
                crackEnv *= crackDecay;
                thumpEnv *= thumpDecay;
            }
            if (boomEnv > 1e-4f) {
                boomLp1 += (white - boomLp1) * boomA;
                boomLp2 += (boomLp1 - boomLp2) * boomA;
                out += boomLp2 * boomEnv * 6f;
                boomEnv *= boomDecay;
            }
            if (whooshEnv > 1e-4f) {
                wHi1 += (white - wHi1) * wHiA; wHi2 += (wHi1 - wHi2) * wHiA;
                wLo1 += (white - wLo1) * wLoA; wLo2 += (wLo1 - wLo2) * wLoA;
                out += (wHi2 - wLo2) * whooshEnv * 1.4f;
                whooshEnv *= whooshDecay;
            }
            buf[i] = limit(out * level);
        }
    }
}
