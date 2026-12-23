package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.utils.Disposable;

/**
 * Plays {@link WindSynth} (the wind and the dogfight's sounds, one stream, so no voice pool to
 * run out of) on one AudioDevice from its own thread. Desktop only: the browser has neither.
 */
public final class WindAudio implements Disposable {
    public final WindSynth synth = new WindSynth();
    private volatile boolean running = true;
    private final AudioDevice device;
    private final long joinMillis;
    private final Thread thread;

    public WindAudio() { this(Gdx.audio.newAudioDevice(WindSynth.RATE, true), 500); }

    /** Takes over `device`: the audio thread disposes it. `joinMillis` (> 0) is the longest {@link #dispose} waits. */
    WindAudio(AudioDevice device, long joinMillis) {
        this.device = device;
        this.joinMillis = joinMillis;
        thread = new Thread(this::loop, "wind-audio");
        thread.setDaemon(true);
        thread.start();
    }

    public void setSpeed(float s) { synth.speed = s; }
    public void fire() { synth.fire(); }
    public void enemyShot(float volume) { synth.enemyShot(volume); }
    public void boom(float volume) { synth.boom(volume); }
    public void whoosh(float volume) { synth.whoosh(volume); }

    private void loop() {
        try {
            float[] buf = new float[WindSynth.CHUNK];
            while (running) {
                synth.fill(buf);
                device.writeSamples(buf, 0, buf.length);   // blocks until the device takes it
            }
        } finally {
            device.dispose();   // only here: the caller's join can time out with a write still running
        }
    }

    /** Stops the sound, waiting at most `joinMillis`; a write blocked for longer frees the device when it returns. */
    @Override public void dispose() {
        running = false;
        try { thread.join(joinMillis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
