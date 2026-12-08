package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.utils.Disposable;

/**
 * Low-passed noise whose loudness and brightness follow airspeed, plus the dogfight's two sounds:
 * a short gun crack per round and a low boom for flak and explosions, synthesised on the same
 * stream (one AudioDevice, no voice pool to run out of). Desktop only: the browser has neither.
 */
public final class WindAudio implements Disposable {
    private static final int RATE = 22050, CHUNK = 512;
    private static final float GAIN_TIME = 0.09f;   // seconds for the volume to follow speed
    private static final float GAIN_K = 1f - (float) Math.exp(-1.0 / (RATE * GAIN_TIME));
    private volatile float speed;
    private volatile boolean running = true;
    private final AudioDevice device;
    private final Thread thread;

    public WindAudio() {
        device = Gdx.audio.newAudioDevice(RATE, true);
        thread = new Thread(this::loop, "wind-audio");
        thread.setDaemon(true);
        thread.start();
    }

    public void setSpeed(float s) { speed = s; }

    private int pendingShots;
    private float pendingBoom;

    /** One round leaving the gun. */
    public synchronized void fire() { pendingShots++; }

    /** A pursuer's round, 0..1 by distance: a dull thump, no crack, so it reads as someone else's gun. */
    public synchronized void enemyShot(float volume) { pendingEnemy = Math.max(pendingEnemy, Math.min(1f, volume)); }

    private float pendingEnemy;

    private synchronized float takeEnemy() { float v = pendingEnemy; pendingEnemy = 0; return v; }

    /** A boom, 0..1 (scaled by the caller for distance); overlapping booms keep the loudest. */
    public synchronized void boom(float volume) { pendingBoom = Math.max(pendingBoom, Math.min(1f, volume)); }

    /** A ring boost: a rising rush of air, 0..1. */
    public synchronized void whoosh(float volume) { pendingWhoosh = Math.max(pendingWhoosh, Math.min(1f, volume)); }

    private float pendingWhoosh;

    private synchronized float takeWhoosh() { float v = pendingWhoosh; pendingWhoosh = 0; return v; }

    private synchronized int takeShots() { int n = pendingShots; pendingShots = 0; return n; }

    private synchronized float takeBoom() { float v = pendingBoom; pendingBoom = 0; return v; }

    private void loop() {
        float[] buf = new float[CHUNK];
        RandomXS128 rng = new RandomXS128(1);
        float lp1 = 0, lp2 = 0, gain = 0;
        float crackEnv = 0, crackDecay = 0, crackLp = 0, thumpEnv = 0, thumpLp = 0, boomEnv = 0, boomLp1 = 0, boomLp2 = 0;
        final float crackA = 1f - (float) Math.exp(-2 * Math.PI * 1800 / RATE);   // high-pass corner for the crack
        final float thumpA = 1f - (float) Math.exp(-2 * Math.PI * 260 / RATE);
        final float boomA = 1f - (float) Math.exp(-2 * Math.PI * 120 / RATE);
        final float thumpDecay = (float) Math.exp(-1.0 / (RATE * 0.05));
        final float boomDecay = (float) Math.exp(-1.0 / (RATE * 0.45));
        // Whoosh: band-passed noise whose band sweeps up ~600 Hz -> 4 kHz as it fades over ~0.3 s.
        final float whooshDecay = (float) Math.exp(-1.0 / (RATE * 0.22));
        float whooshEnv = 0, whooshAge = 0, wLo1 = 0, wLo2 = 0, wHi1 = 0, wHi2 = 0;
        while (running) {
            // Each new round restarts the crack, its length varied a little so a held trigger
            // doesn't machine-gun one identical sample (audio-only RNG).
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
            whooshAge += (float) CHUNK / RATE;
            float s = speed;
            float targetGain = 0.5f * (float) Math.pow(MathUtils.clamp(s / 180f, 0f, 1f), 1.5);
            float cutoff = 200f + s * 30f;                                 // Hz
            float a = 1f - (float) Math.exp(-2 * Math.PI * cutoff / RATE);
            for (int i = 0; i < CHUNK; i++) {
                gain += (targetGain - gain) * GAIN_K;   // per audio sample, fixed rate
                float white = rng.nextFloat() * 2 - 1;
                lp1 += (white - lp1) * a;
                lp2 += (lp1 - lp2) * a;
                float out = lp2 * gain * 2.5f;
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
                buf[i] = MathUtils.clamp(out, -1f, 1f);
            }
            device.writeSamples(buf, 0, CHUNK);   // blocks until the device takes it
        }
    }

    @Override public void dispose() {
        running = false;
        try { thread.join(500); } catch (InterruptedException ignored) { }
        device.dispose();
    }
}
