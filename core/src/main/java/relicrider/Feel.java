package relicrider;

/**
 * View-only feedback (game-feel): trauma shake and the crash hold. Nothing in the simulation reads
 * it. Trauma (0..1) is what events add; the visible shake is trauma squared times the motion
 * setting, so small hits barely move the view and a crash rocks it. The shake is smooth noise
 * sampled at a fixed rate of time, so it has the same speed at 60 and 240 fps.
 */
public final class Feel {
    /** Trauma lost per second: a full shake is gone in 1 / DECAY s. */
    public static final float DECAY = 1.6f;
    /** Degrees of camera yaw and pitch at full trauma and full motion. */
    public static final float MAX_ANGLE = 2.5f;
    /** Noise samples per second: the shake's speed. */
    public static final float FREQ = 18f;

    /** The player's motion setting times the designer's hitShake, 0..1+; 0 turns shake off. */
    public float motion = 1f;
    private float trauma, time;

    public void add(float amount) { trauma = Math.min(1f, trauma + amount); }

    public float trauma() { return trauma; }

    public void clear() { trauma = 0f; }

    /** Once a frame, on real time. */
    public void update(float dt) {
        time += dt;
        trauma = Math.max(0f, trauma - DECAY * dt);
    }

    /** The visible shake, 0..motion. */
    public float shake() { return trauma * trauma * Math.max(0f, motion); }

    public float yawDeg() { return MAX_ANGLE * shake() * noise(0); }

    public float pitchDeg() { return MAX_ANGLE * shake() * noise(1); }

    /** Smooth value noise in -1..1 along time, one independent channel each. */
    private float noise(int channel) {
        float x = time * FREQ;
        int i = (int) Math.floor(x);
        float f = x - i, u = f * f * (3f - 2f * f);
        float a = hash(i, channel), b = hash(i + 1, channel);
        return a + (b - a) * u;
    }

    private static float hash(int i, int channel) {
        int h = i * 0x27d4eb2d ^ (channel + 7) * 0x165667b1;
        h ^= h >>> 15; h *= 0x85ebca6b; h ^= h >>> 13;
        return (h & 0xffffff) / (float) 0x800000 - 1f;
    }
}
