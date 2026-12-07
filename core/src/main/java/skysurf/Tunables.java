package skysurf;

/**
 * Every number under test. Defaults here; assets/tunables.json overrides any field it names
 * and is re-read on F5. Keep the field names in sync with the JSON.
 */
public final class Tunables {
    // Flight model (mass = 1, so forces are accelerations in m/s^2)
    public float thrust = 30f;          // W, along the nose
    public float liftCoeff = 0.15f;     // deck force = liftCoeff * speed^2 * sin(aoa)
    public float dragCoeff = 0.005f;    // along the velocity, * speed^2
    public float sideslipDrag = 0.3f;   // against sideways (rail-to-rail) motion, * vSide^2
    public float stallAoa = 18f;        // degrees; past it the deck force drops
    public float stallLiftFrac = 0.4f;  // fraction of peak deck force kept past the stall
    public float gravity = 9.8f;

    // Rotation
    public float mouseRollSens = 0.5f;   // degrees of roll per pixel of mouse X
    public float mousePitchSens = 0.35f; // degrees of pitch per pixel of mouse Y
    public boolean invertPitch = false;  // false: mouse up = nose up
    public float tailYawRate = 120f;     // degrees/s while A or D is held (D = nose right); negative flips
    public float angularDamping = 6f;    // 1/s; how quickly roll/pitch momentum dies
    public float selfLevel = 2f;         // 1/s^2; pull back to upright, from any roll angle (0 = off)
    public float finStrength = 6f;       // 1/s; how fast the nose swings into the direction of travel
    public float boardLength = 2f;       // metres; A/D swing the board around its nose

    // Ground and spawn
    public float crashSpeed = 12f;       // vertical m/s into the ground that resets you
    public float groundFriction = 0.6f;  // 1/s while sliding on the ground
    public float spawnAltitude = 60f;
    public float spawnSpeed = 50f;

    // Chase camera
    public float camDistance = 6f;
    public float camHeight = 2f;
    public float camRate = 8f;           // 1/s exponential follow rate
    public float camLevelPull = 1f;      // 0 = camera rolls fully with the board; higher keeps the horizon flatter when upright
    public float lookAhead = 4f;
    public float fovBase = 70f;
    public float fovSpeedGain = 0.35f;    // extra degrees per m/s
    public float fovMaxExtra = 30f;
}
