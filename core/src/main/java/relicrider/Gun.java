package relicrider;

/**
 * Fire rate and heat for a held trigger (dogfight-brief.md). Heat is seconds of fire stored:
 * holding the trigger for gunHeatTime fills it and locks the gun for gunLockout; it drains at
 * gunCoolRate per second whenever the gun is not firing. Plain maths, no Gdx.* calls.
 */
public final class Gun {
    public float heat;        // seconds of fire stored, 0..gunHeatTime
    public float lockout;     // seconds left of an overheat lockout
    public int side = 1;      // which rail the next round leaves from, +1 right, -1 left
    private float cooldown;   // seconds until the next round may leave

    public void reset() { heat = 0; lockout = 0; cooldown = 0; side = 1; }

    public boolean overheated() { return lockout > 0; }

    /** Rounds to fire this step. A fresh press fires at once; holding fires at gunRate. */
    public int update(boolean trigger, Tunables t, float dt) { return update(trigger, t.gunRate, t, dt); }

    /** The same, at another rate (a pursuer's gun); heat and lockout as the player's. */
    public int update(boolean trigger, float rate, Tunables t, float dt) {
        lockout = Math.max(0f, lockout - dt);
        if (!trigger || lockout > 0) {
            heat = Math.max(0f, heat - t.gunCoolRate * dt);
            cooldown = Math.max(cooldown - dt, 0f);
            return 0;
        }
        heat += dt;
        if (heat >= t.gunHeatTime) {
            heat = t.gunHeatTime;
            lockout = t.gunLockout;
        }
        cooldown -= dt;
        int shots = 0;
        float interval = 1f / Math.max(0.1f, rate);
        while (cooldown <= 0f) {
            shots++;
            cooldown += interval;
        }
        return shots;
    }
}
