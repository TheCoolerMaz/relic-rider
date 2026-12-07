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
    // Flight mode. Default "point and thrust": no lift, the velocity turns toward wherever the
    // nose points (3D), gravity is gentle, so looking up with W climbs and diving speeds you up.
    // Round-2 vanilla elytra glide: liftScale 1, follow3d false, gravity 32, headingFollow 2.1, dragH 0.2, dragV 0.4.
    public float liftScale = 0f;         // multiplies the vanilla glide terms below (glideLift, sinkToSpeed, climb)
    public boolean follow3d = true;      // true: velocity turns toward the nose in 3D, keeping its speed;
                                         // false: vanilla, horizontal velocity blends toward the heading
    public float gravity = 14f;          // vanilla elytra uses 32 (0.08 blocks/tick^2)

    // Glide (vanilla elytra), scaled by liftScale
    public float glideLift = 0.75f;      // fraction of gravity cancelled when level (scaled by cos^2 pitch)
    public float sinkToSpeed = 2f;       // 1/s; sink speed turned into forward speed (0.1 per tick)
    public float climbCost = 0.8f;       // 1/s; horizontal speed spent climbing (0.04 per tick)
    public float climbGain = 3.2f;       // vertical speed gained per unit of horizontal speed spent
    public float headingFollow = 8f;     // 1/s; how fast the velocity turns toward the nose (vanilla: 2.1, horizontal only)
    public float followFullSpeed = 30f;  // m/s; below this the velocity follows the nose less (with speed^2, follow3d), so a slow board drops
    public float dragH = 0.1f;           // 1/s; horizontal drag (vanilla x0.99 per tick = 0.2)
    public float dragV = 0.1f;           // 1/s; vertical drag (vanilla x0.98 per tick = 0.4)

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
    public float angularDamping = 6f;    // 1/s; how quickly roll/pitch momentum dies
    public float boardLength = 2.4f;     // metres

    // A/D: slide that curves. A tap sidesteps; holding it, the nose turns toward the slide.
    public float strafeAccel = 40f;      // m/s^2 sideways (board's right) while A or D is held
    public float maxStrafeSpeed = 15f;   // m/s sideways cap
    public float slideDamping = 4f;      // 1/s; how fast the sidestep dies once released (or reversed)
    public float carveTurnRate = 120f;   // deg/s of turn at full slide speed, scaling with slide^2 (D = nose right)
    public float carveEase = 10f;        // 1/s; how quickly the turn rate eases in and out
    public float maxLean = 30f;          // degrees the board leans into the slide (visual only)
    public float yawPivot = 1f;          // where the carve turns the board: 1 = around the nose (original design), 0 = centre

    // Ground and spawn
    public float crashSpeed = 15f;       // vertical m/s into the ground that resets you
    public float groundFriction = 0.6f;  // 1/s while sliding on the ground
    public float spawnAltitude = 80f;
    public float spawnSpeed = 50f;

    // Chase camera
    public float camDistance = 6f;
    public float camHeight = 2f;
    public float camRate = 25f;          // 1/s exponential follow rate; high = locked to the board like the mod
    public float camLevelPull = 0f;      // 0 = camera rolls fully with the board, as in the mod; higher keeps the horizon flatter when upright
    public float lookAhead = 4f;
    public float fovBase = 70f;
    public float fovSpeedGain = 0.35f;   // extra degrees per m/s
    public float fovMaxExtra = 30f;
}
