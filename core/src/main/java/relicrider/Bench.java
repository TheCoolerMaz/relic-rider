package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.profiling.GLProfiler;
import com.badlogic.gdx.utils.FloatArray;

/**
 * Frame-time benchmark for captures (`-Pbench=<s>` on desktop, `?bench=<s>` in the browser): after
 * WARMUP seconds it times every frame (wall clock between render calls, so GPU work shows once the
 * driver's queue fills; the desktop turns vsync off for it), then counts draw calls and triangles with
 * libGDX's GLProfiler over COUNTED more frames, untimed: the profiler calls glGetError after every GL
 * call, which stalls WebGL (250 ms frames instead of 16) and slows the desktop too. Then it logs one
 * line and, on desktop, quits. The F3 HUD's fps is capped at 60 by vsync, so it cannot show a small
 * change; this can.
 */
final class Bench {
    static final float WARMUP = 3f;
    static final int COUNTED = 30;

    private final float seconds;
    private final GLProfiler profiler;
    private final FloatArray ms = new FloatArray(), work = new FloatArray(), calls = new FloatArray(), tris = new FloatArray();
    private long last, start;
    private float elapsed;

    Bench(float seconds) {
        this.seconds = seconds;
        profiler = new GLProfiler(Gdx.graphics);
    }

    /** Called at the start of every render: books the frame just finished. True once the run is over. */
    boolean frame() {
        long now = System.nanoTime();
        if (last != 0) {
            float dt = (now - last) / 1e9f;
            elapsed += dt;
            if (profiler.isEnabled()) {
                calls.add(profiler.getDrawCalls());
                tris.add(profiler.getVertexCount().total / 3f);
            } else if (elapsed > WARMUP) ms.add(dt * 1000f);
        }
        last = start = now;
        if (elapsed > WARMUP + seconds && !profiler.isEnabled()) profiler.enable();
        profiler.reset();
        if (calls.size < COUNTED) return false;
        profiler.disable();
        return true;
    }

    /**
     * Called at the end of render: the CPU time this frame's update and draw calls took (the browser
     * caps frames at the display's rate, so the interval alone cannot show headroom there).
     */
    void endFrame() {
        if (elapsed > WARMUP && !profiler.isEnabled()) work.add((System.nanoTime() - start) / 1e6f);
    }

    String summary() {
        float[] s = ms.toArray();
        java.util.Arrays.sort(s);
        float mean = 0f;
        for (float v : s) mean += v;
        mean /= Math.max(1, s.length);
        float p95 = s.length == 0 ? 0f : s[Math.min(s.length - 1, (int) (s.length * 0.95f))];
        int slow = 0;
        for (float v : s) if (v > 20f) slow++;   // missed a 60 Hz frame
        // Built by hand: TeaVM's String.format throws on this pattern in the browser.
        return "BENCH frames " + s.length + "  mean " + f2(mean) + " ms  p95 " + f2(p95) + " ms  over 20 ms "
                + f2(100f * slow / Math.max(1, s.length)) + "%  cpu in render " + f2(avg(work)) + " ms  draw calls "
                + Math.round(avg(calls)) + "  triangles " + Math.round(avg(tris));
    }

    private static String f2(float v) {
        int c = Math.round(v * 100f);
        return c / 100 + "." + (c % 100 < 10 ? "0" : "") + c % 100;
    }

    private static float avg(FloatArray a) {
        float t = 0f;
        for (int i = 0; i < a.size; i++) t += a.get(i);
        return t / Math.max(1, a.size);
    }
}
