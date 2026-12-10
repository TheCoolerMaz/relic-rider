package relicrider;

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
    // World shape. planetRadius 0 = the infinite flat plane; > 0 = a globe of that radius (metres),
    // spawn at its north pole, gravity toward its centre.
    public float planetRadius = 5000f;
    public float terrainRelief = 380f;   // globe: the tallest hills and ridges, metres above sea level (0 = a smooth sphere).
                                         // Flat round the spawn, full height ~2.2 km out; lakes stay at sea level (Terrain)
    public boolean followCurve = true;   // globe: level flight follows the curve (off: straight flight climbs away)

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
    public float headingFollow = 13.8f;  // 1/s; how fast the velocity turns toward the nose (vanilla: 2.1, horizontal only)
    public float sagCancel = 1f;         // follow3d: share of gravity's sideways pull on the path cancelled while the
                                         // board has grip, so it flies exactly where it points (0 = path sags below the nose)
    public float followFullSpeed = 30f;  // m/s; below this the velocity follows the nose less (with speed^2, follow3d), so a slow board drops
    public float dragH = 0.1f;           // 1/s; horizontal drag (vanilla x0.99 per tick = 0.2)
    public float dragV = 0.1f;           // 1/s; vertical drag (vanilla x0.98 per tick = 0.4)

    // Race mode (race-brief.md): a closed loop of gates around the spawn point, timed laps, a ghost.
    public boolean race = true;          // false = free flight
    public int raceGates = 20;
    public float raceLoopRadius = 1500f; // metres from the spawn point (north pole on the globe)
    public float raceWobble = 250f;      // metres each gate strays in or out from the loop
    public float raceMinHeight = 30f;
    public float raceMaxHeight = 105f;
    public float raceGateRadius = 15f;
    public float raceRespawnSpeed = 100f;// m/s after a crash, just past the last gate passed

    // Endless run (race-brief.md, "Endless run"): Free flight's track, generated ahead as you fly,
    // wandering round the globe; turrets beside its gates, hunters from the second tier. Gates use
    // raceGateRadius and raceMin/MaxHeight.
    public float endlessLegMin = 350f;   // m between gates (the loop's measured 352-636)
    public float endlessLegMax = 600f;
    public float endlessTurn = 35f;      // deg each leg may turn from the last, either way
    public int endlessTierGates = 12;    // gates per tier (~20 s at cruise); each tier adds turrets and a hunter
    public int endlessMaxHunters = 4;    // hunters alive at once, at most (tier n allows n)
    public float endlessGateHeal = 6f;   // health back per gate flown through (~3.5 hp/s at a gate every 1.7 s)
    public float endlessTurretCombo = 0.5f; // combo added per turret shot down
    public float endlessHunterCombo = 1f;   // per hunter down (shot, or flown into the scenery chasing you)
    public float endlessComboMax = 8f;   // combo cap

    // Dogfight mode, phase A (dogfight-brief.md): a gun, target balloons and flak turrets on pillar
    // tops. Wins over race when both are on.
    public boolean dogfight = false;
    public int dogfightTurrets = 6;      // two clusters, ~1.3 and ~1.6 km from spawn
    public int dogfightBalloons = 4;     // practice targets down the spawn run; they don't shoot
    public float playerHp = 100f;
    public float gunRate = 12f;          // rounds/s, alternating rails (hold left mouse)
    public float gunMuzzleSpeed = 700f;  // m/s, added to the board's own velocity
    public float gunRoundLife = 0.9f;    // s; reach (700 + 209) x 0.9 = 818 m at cruise
    public float gunSpread = 0.3f;       // degrees, cone half-angle
    public float gunHeatTime = 4f;       // s of continuous fire that overheats the gun
    public float gunCoolRate = 1f;       // s of heat shed per second while not firing
    public float gunLockout = 2f;        // s the gun stays locked after overheating
    public float gunAssistDeg = 5f;      // nose within this of the locked target: rounds fly at it; further, they bend this much toward it; 0 = off
    public float lockCone = 15f;         // degrees from the rounds' path a target must be within to lock (and inside gun reach)
    public float lockKeep = 30f;         // degrees: the lock holds until the target leaves this cone, dies or goes out of reach
    public float targetHitRadius = 6f;   // m; balloons and turrets (fattened: hits within this of the centre)
    public float turretHp = 12f;         // a round does 1
    public float balloonHp = 2f;         // two rounds pop one (designer, 2026-12-07)
    public float coreHp = 4f;            // the campaign's relic: four rounds (designer, 2026-12-09; was 36)
    public float coreHitRadius = 6f;     // m; the drawn core is 4.5 m with its gyroscope 4.2 m round it
    public float flakRange = 900f;       // m; beats the gun's reach so turrets can't be sniped
    public float flakShellSpeed = 550f;  // m/s; ~1.7x the board's 320 m/s cruise (maxThrust 400), as the brief's 350 was to 209
    public float flakWarn = 0.6f;        // s the turret glows before a burst
    public float flakBurst = 0.5f;       // s the burst lasts
    public int flakShells = 5;           // shells per burst
    public float flakReload = 2.5f;      // s between bursts
    public float flakSpread = 1.2f;      // degrees
    public float flakBlastRadius = 5f;   // m; shells burst at the aimed point (a time fuse)
    public float flakDamage = 8f;        // per shell bursting within the blast radius
    public float hitShake = 0.6f;        // 0..1 camera shake when flak hits you; 0 = off

    // Sound mix (WindSynth, measured in WindSynthTest). The player's own sliders (Volume, Music,
    // Effects) sit on top of this, in Preferences, not here.
    public float windDb = -24f;          // dB on the wind bed: at 0 it ran at -1 LUFS and clipped at cruise,
                                         // 19 dB over the gun; at -24 it sits under the gun and booms
    public float musicDb = -8f;          // dB on the soundtrack (files at -16 LUFS): -24 LUFS, about the cruise
                                         // wind (-25) and 5 dB under a dogfight's effects (-19)

    // Dogfight phase B (dogfight-brief.md): pursuers, boards flown by the same flight model with
    // player inputs only. On with dogfight and pursuit both true: no balloons or turrets, waves of
    // 1, 2, ... pursuitWaves pursuers. Sized against the designer's 320 m/s cruise (maxThrust 400).
    public boolean pursuit = false;
    public int pursuitWaves = 3;         // the last wave has this many pursuers
    public float pursuerSpeedScale = 0.83f; // its maxThrust = maxThrust x this: cruise 276 against the player's 320 m/s (designer: 20% under the old 345, 2026-12-07)
    public float pursuerMaxTurn = 60f;   // deg/s its pilot holds the path's turn under (player sustains 86 at 183 m/s)
    public float pursuerRollRate = 300f; // deg/s its pilot rolls at, at most
    public float pursuerReaction = 0.35f;// s; it reads the player's position and velocity this late
    public float pursuerRamReaction = 0.1f; // s; the same once it has committed to a ram (Pursuer.ram), so it follows a player's last-second aim
    public float pursuerSight = 1500f;   // m
    public float pursuerCone = 120f;     // deg, full width of its view while unaware (all round once aware)
    public float pursuerGunRate = 8f;    // rounds/s; same heat rules as the player's gun
    public float pursuerGunSpread = 1f;  // deg
    public float pursuerDamage = 6f;     // per round
    public float pursuerHp = 12f;        // the player's rounds do 1
    public float pursuerHitRadius = 18f; // m: the player's rounds hit within this of a pursuer (3x the old 6, with its drawn size; designer 2026-12-07)
    public float playerHitRadius = 3f;   // m: a pursuer's rounds hit within this of the player
    public float pursuerFireCone = 3f;   // deg off its lead point it fires within
    public float pursuerFireRange = 600f;// m
    public float pursuerLeash = 3000f;   // m from its post before it gives up and goes back
    public float pursuerForget = 8f;     // s without sight of the player before it goes back
    public float pursuerSpawnDistance = 2000f;
    public float pursuerAltitude = 150f; // m; spawn and patrol height

    // Ceiling (thin air, FlightModel.ceiling), dogfight modes only: from ceilingBand below it the steepest
    // climb tapers to level, so no board (player or pursuer) fights above it. Clouds sit at 190-460 m, pillars up to 290 m.
    public float ceiling = 700f;         // m; 0 = no ceiling
    public float ceilingBand = 200f;     // m below the ceiling where climbs start to flatten

    // Turn drag: every turn of the path costs speed, speed x e^(-turnDrag x radians turned), from any
    // source (bank, pitch, mouse yaw, A/D slide). Straight flight costs nothing. 0.25: a 90 deg turn sheds ~32%.
    public float turnDrag = 0.25f;

    // Ring boost: flying through a ring (a race gate, or a scenery ring in free flight and the
    // dogfight modes) adds ringBoost m/s along the path, spread over ringBoostTime, never past
    // ringBoostCap x maxThrust. What brings it back: above cruise thrust fades and drag acts, so with
    // W held the excess decays at ~0.5/s (320 -> 370, 345 after 1 s, 334 after 2 s); without W at dragH.
    public float ringBoost = 50f;        // m/s per ring; 0 = off
    public float ringBoostTime = 0.3f;   // s the surge is spread over
    public float ringBoostCap = 1.2f;    // x maxThrust: 480 m/s at the designer's 400

    // Thrust (Do a Barrel Roll): accel * (1 - speed / maxThrust) along the nose while W is held
    public float maxThrust = 240f;       // m/s; mod default 2 blocks/tick = 40, slider 0.1-10 (2-200); past the slider for 2x speed
    public float thrustAccel = 160f;     // m/s^2; mod default 0.1 blocks/tick^2 = 40, slider 0.1-1 (40-400)

    // Banking and righting (Do a Barrel Roll)
    public float bankingStrength = 34.5f;// mod default 20; turn into the bank at 1.5 * strength deg/s at knife edge; nose drops when banked
    public float bankRollFade = 90f;     // deg/s; ours: banking scales by 1 / (1 + (roll rate / this)^2), so a 1 s barrel roll
                                         // (360 deg/s) gets ~6% of it and keeps its height; 0 = off (the mod's full banking)
    public float rightingStrength = 0f;  // roll back to upright, only within +-105 deg; mod default off (50 when on)

    // Rotation input (ours, tuned in playtests)
    public float mouseRollSens = 0.8625f;// degrees of roll per pixel of mouse X
    public float mousePitchSens = 0.9f;  // degrees of pitch per pixel of mouse Y
    public float mouseScale = 0.14f;     // all mouse motion, before the sensitivities: the desktop input every tuning round
                                         // before 2026-12-07 was made with delivered 0.14x the raw counts (libGDX kept only the
                                         // last event per frame; mouse_probe.py, legacy mode: 84/600, 210/1500, 620/6000)
    public float webMouseScale = 0.5f;   // browser, only when it refuses raw pointer lock: Chromium 158 on Linux/Wayland reports
                                         // exactly 2x the device counts at every speed (scripts/mouse_probe.py, 2026-12-07)
    public float mouseYawSens = 0.2f;    // degrees the nose also swings toward mouse X, per pixel: flat (about world up),
                                         // scaled by how upright the board is (so it fades out at knife edge)
    public boolean invertPitch = false;  // false: mouse up = nose up
    public float angularDamping = 6f;    // 1/s; how quickly roll/pitch momentum dies
    public float boardLength = 2.4f;     // metres

    // A/D: carve (2026-12-07, like a snowboard or surfboard on its rail). The board tips onto its rail, on top of the
    // mouse roll, and the gripping rail turns nose and path together about the un-edged deck normal: no slip, no
    // nose drop. Holding D at 320 m/s: 45 deg lean in 0.3 s, path turning ~45 deg/s, slip under 2 deg; at 100 m/s
    // ~70 deg/s. What limits it: the rail's grip. A slow board asks more than it holds and washes out into the skid below.
    public float edgeMax = 45f;          // deg of lean at full edge (0 = no carve: A/D is the skid alone)
    public float edgeRate = 150f;        // deg/s the board tips onto and off its rail (full edge in 0.3 s)
    public float carveRate = 70f;        // deg/s the path turns at full edge at 100 m/s (0 = no carve)
    public float carveWiden = 0.38f;     // faster = wider arc: the rate x (100/speed)^this (45 deg/s at 320 m/s)
    public float carveGrip = 150f;       // m/s^2 of sideways grip the rail holds at 100 m/s, x (speed/100)^2;
                                         // a carve asking more washes out (from ~85 m/s down) and the rest skids
    public float carveDrag = 0.3f;       // share of a clean carve's turn that turnDrag charges (the skid pays all of it)

    // A/D skid, what the carve's rail can't hold: push the tail out against the airflow. The push holds the tail out at a slip angle where
    // it balances the airflow's pull back into line (which grows with speed^2), and the slipped board
    // is shoved sideways, so the path bends: a slide that turns, held in check by speed.
    // D pushes the tail left: nose right. "At 100 m/s" values scale with speed as noted.
    public float tailPush = 300f;        // deg/s^2 of spin the push adds while A or D is held
    public float tailSpinDamping = 2.5f; // 1/s; spin damping (with no airflow, top spin = tailPush / this)
    public float airAlign = 15f;         // 1/s^2 at 100 m/s, x (speed/100)^2: airflow turning the nose back into line
                                         // with the travel, per unit sin(slip). Higher = less tail-out
    public float sideGrip = 3f;          // 1/s at 100 m/s, x speed/100: how fast sideways slip becomes a turn of the path
    public float yawPivot = 0.8f;        // where it pivots: 1 = the nose, 0 = the centre

    // Ground and spawn
    public float crashSpeed = 15f;       // m/s into the ground's face (flat or a hillside) that resets you
    public float groundFriction = 0.6f;  // 1/s while sliding on the ground
    public float spawnAltitude = 80f;
    public float spawnSpeed = 50f;

    // Chase camera
    public float camDistance = 7f;
    public float camHeight = 0.4f;       // camera this far above the board; near board height so it reads level
                                         // (higher = the board climbs toward the vanishing point on screen)
    public float camEdgeFollow = 0.5f;   // share of the carve's lean the camera rolls with (1 = all of it, as for the mouse roll)
    public float camTravelBlend = 0.6f;  // 0 = look along the nose; higher leans the view toward the direction of travel,
                                         // so in a slide you see the tail kick out (in normal flight they line up)
    public float camRate = 25f;          // 1/s exponential follow rate; high = locked to the board like the mod
    public float camLevelPull = 0f;      // 0 = camera rolls fully with the board, as in the mod; higher keeps the horizon flatter when upright
    public float fovBase = 70f;
    public float fovSpeedGain = 0.06f;   // extra degrees per m/s (reaches the cap near top speed)
    public float fovMaxExtra = 12f;      // degrees; wider stretches the curved planet at the screen edges

    // Her pigtails (HairChain): hang still, stream back in the airflow at speed (HairTest holds the angles)
    public float hairDrag = 1.3e-3f;     // airflow pull per (m/s)^2 of airspeed: ~45 deg back at 100 m/s, near flat at 320
    public float hairFlutter = 0.25f;    // the tips' flutter, a share of the airflow's pull
    public float hairDamping = 6f;       // 1/s; a jolt dies out in ~1.5 s
    public float hairShape = 1f;         // how hard each segment is pulled back to its rest shape (x the chain's own)
}
