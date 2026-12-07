package skysurf;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.utils.Disposable;

/** Low-passed noise whose loudness and brightness follow airspeed. The one sound on the verb. */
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

    private void loop() {
        float[] buf = new float[CHUNK];
        RandomXS128 rng = new RandomXS128(1);
        float lp1 = 0, lp2 = 0, gain = 0;
        while (running) {
            float s = speed;
            float targetGain = 0.5f * (float) Math.pow(MathUtils.clamp(s / 180f, 0f, 1f), 1.5);
            float cutoff = 200f + s * 30f;                                 // Hz
            float a = 1f - (float) Math.exp(-2 * Math.PI * cutoff / RATE);
            for (int i = 0; i < CHUNK; i++) {
                gain += (targetGain - gain) * GAIN_K;   // per audio sample, fixed rate
                float white = rng.nextFloat() * 2 - 1;
                lp1 += (white - lp1) * a;
                lp2 += (lp1 - lp2) * a;
                buf[i] = lp2 * gain * 2.5f;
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
