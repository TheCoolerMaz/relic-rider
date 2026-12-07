package skysurf;

/**
 * Every number under test. Defaults here; assets/tunables.json overrides any field it names
 * and is re-read on F5. Keep the field names in sync with the JSON.
 *
 * The glide numbers are vanilla Minecraft's elytra rules and the thrust/banking/righting ones
 * are Do a Barrel Roll's (reference/do-a-barrel-roll), converted from per-tick (20 Hz, blocks)
 * to per-second (metres): 1 block/tick = 20 m/s, 1 block/tick^2 = 400 m/s^2, and a per-tick
 * multiplier m becomes the rate -ln(m) * 20 per second.
 */
public final class Tunables {
    // Glide (vanilla elytra)
    public float gravity = 32f;          // 0.08 blocks/tick^2
    public float glideLift = 0.75f;      // fraction of gravity cancelled when level (scaled by cos^2 pitch)
    public float sinkToSpeed = 2f;       // 1/s; sink speed turned into forward speed (0.1 per tick)
    public float climbCost = 0.8f;       // 1/s; horizontal speed spent climbing (0.04 per tick)
    public float climbGain = 3.2f;       // vertical speed gained per unit of horizontal speed spent
    public float headingFollow = 2.1f;   // 1/s; horizontal velocity swings toward the nose (10% per tick)
    public float dragH = 0.2f;           // 1/s; horizontal drag (x0.99 per tick)
    public float dragV = 0.4f;           // 1/s; vertical drag (x0.98 per tick)

    // Thrust (Do a Barrel Roll): accel * (1 - speed / maxThrust) along the nose while W is held
    public float maxThrust = 80f;        // m/s; mod default 2 blocks/tick = 40, slider 0.1-10 (2-200)
    public float thrustAccel = 80f;      // m/s^2; mod default 0.1 blocks/tick^2 = 40, slider 0.1-1 (40-400)

    // Banking and righting (Do a Barrel Roll)
    public float bankingStrength = 20f;  // turn into the bank at 1.5 * strength deg/s at knife edge; nose drops when banked
    public float rightingStrength = 0f;  // roll back to upright, only within +-105 deg; mod default off (50 when on)

    // Rotation input (ours, tuned in playtests)
    public float mouseRollSens = 0.5f;   // degrees of roll per pixel of mouse X
    public float mousePitchSens = 1.05f; // degrees of pitch per pixel of mouse Y
    public boolean invertPitch = false;  // false: mouse up = nose up
    public float tailYawRate = 108f;     // degrees/s while A or D is held (D = nose right); mod's rudder keys: 1800 * 0.4 * 0.15
    public float angularDamping = 6f;    // 1/s; how quickly roll/pitch momentum dies
    public float boardLength = 2.4f;     // metres; A/D swing the board around its nose

    // Ground and spawn
    public float crashSpeed = 15f;       // vertical m/s into the ground that resets you
    public float groundFriction = 0.6f;  // 1/s while sliding on the ground
    public float spawnAltitude = 80f;
    public float spawnSpeed = 50f;

    // Chase camera
    public float camDistance = 6f;
    public float camHeight = 2f;
    public float camRate = 8f;           // 1/s exponential follow rate
    public float camLevelPull = 1f;      // 0 = camera rolls fully with the board; higher keeps the horizon flatter when upright
    public float lookAhead = 4f;
    public float fovBase = 70f;
    public float fovSpeedGain = 0.35f;   // extra degrees per m/s
    public float fovMaxExtra = 30f;
}
