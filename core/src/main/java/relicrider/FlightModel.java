package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/**
 * The flying surfboard. Local axes: nose = -Z, deck normal = +Y, right rail = +X.
 * Plain maths only (no Gdx.* calls) so it runs in unit tests.
 *
 * Thrust, banking and righting follow Do a Barrel Roll. By default the board flies where it
 * points (velocity turns toward the nose in 3D, no lift); with liftScale 1 and follow3d off it
 * glides by vanilla Minecraft's elytra rules instead (checked against the 1.21.10 client's
 * bytecode). See Tunables for the unit conversions.
 *
 * "Up" is local: world +Y on the flat world, away from the centre on a globe (planetRadius > 0).
 * With followCurve the board and its path are turned with local up as it moves, so level flight
 * follows the planet's curve.
 */
public final class FlightModel {
    public static final float GROUND_CLEARANCE = 0.3f;
    /** Do a Barrel Roll only rights the board within this roll angle (radians, ~104.6 deg). */
    public static final float RIGHTING_CUTOFF = (float) Math.sqrt(10.0 / 3.0);

    public final Vector3 pos = new Vector3();
    public final Vector3 vel = new Vector3();
    public final Quaternion rot = new Quaternion();
    public float rollVel, pitchVel; // rad/s about the nose axis and the rail axis
    public float mouseYawVel;       // rad/s of flat turn from mouse X, + = nose right
    public float tailSpin;          // rad/s about the deck normal from the tail push, + = nose right
    /** A/D carve: radians the board is tipped onto its rail on top of the mouse roll, + = right rail down (D). */
    public float edge;
    /** Share of the carve the rail could not hold this step, 0..1: that share of A/D became the tail skid. */
    public float washout;

    // Read-outs for the HUD
    public float speed, pitchDeg, rollDeg, climbRate, slipDeg, altitude;
    public boolean onGround, crashed;
    /** Seconds of ring boost surge still to come (Tunables.ringBoost), and the last ring that gave one. */
    public float boostLeft;
    private int boostRing = Integer.MIN_VALUE;
    private float sinceBoost;
    /** m/s^2 of speed the last step's turns cost (turn drag): banks, pulls and A/D slides; read by the view's vapour trails. */
    public float turnShed;

    public final Vector3 fwd = new Vector3(), up = new Vector3(), right = new Vector3();
    /** Away from the ground here: +Y when flat, from the planet's centre on a globe. */
    public final Vector3 localUp = new Vector3(0, 1, 0);
    public final Planet planet = new Planet();
    private final Vector3 newUp = new Vector3(), hr = new Vector3();
    private final Vector3 tmp = new Vector3(), nose = new Vector3(), dir0 = new Vector3(), cross = new Vector3();
    /** The deck normal without the carve's edge: what the carve, the skid and mouse yaw turn about. */
    private final Vector3 baseUp = new Vector3(), baseRight = new Vector3();
    private float turnAccum;        // radians the path turned this step (gravity excluded), for turn drag
    private final Quaternion q = new Quaternion();

    public void reset(Tunables t) {
        planet.set(t.planetRadius, t.terrainRelief);
        pos.set(0, t.spawnAltitude, 0);   // the flat origin, or the globe's north pole
        rot.idt();
        vel.set(0, 0, -t.spawnSpeed);
        rollVel = pitchVel = mouseYawVel = 0;
        tailSpin = 0;
        edge = washout = 0;
        boostLeft = 0;
        boostRing = Integer.MIN_VALUE;
        crashed = onGround = false;
        planet.upAt(pos, localUp);
        altitude = planet.altitude(pos);
        updateAxes();
    }

    /** Place the board at `p`, nose along unit `forward`, deck up along local up, at `speed`. */
    public void resetTo(Tunables t, Vector3 p, Vector3 forward, float speed) {
        reset(t);
        pos.set(p);
        planet.upAt(pos, localUp);
        // Level the heading onto the horizon here: on a globe, a gate's forward is tilted ~3.4 deg
        // relative to the horizon 300 m away, which spawned the board diving.
        Vector3 back = new Vector3(forward).mulAdd(localUp, -forward.dot(localUp)).nor().scl(-1f);
        Vector3 rightAxis = new Vector3(localUp).crs(back).nor();   // x = y cross z
        Vector3 upAxis = new Vector3(back).crs(rightAxis).nor();     // y = z cross x
        rot.setFromMatrix(true, Basis.set(new com.badlogic.gdx.math.Matrix4(), rightAxis, upAxis, back, Vector3.Zero));
        rot.nor();
        updateAxes();
        vel.set(fwd).scl(speed);
        altitude = planet.altitude(pos);
        pitchDeg = pitchAngle() * MathUtils.radDeg;
        rollDeg = rollAngle() * MathUtils.radDeg;
    }

    public void updateAxes() {
        fwd.set(0, 0, -1).mul(rot);
        up.set(0, 1, 0).mul(rot);
        right.set(1, 0, 0).mul(rot);
    }

    /** Roll about the nose relative to upright, radians, + = right rail down. */
    public float rollAngle() {
        return MathUtils.atan2(-right.dot(localUp), up.dot(localUp));
    }

    /** Nose angle above the horizon, radians. */
    public float pitchAngle() {
        return (float) Math.asin(MathUtils.clamp(fwd.dot(localUp), -1f, 1f));
    }

    public void step(BoardInput in, Tunables t, float dt) {
        planet.set(t.planetRadius, t.terrainRelief);
        planet.upAt(pos, localUp);
        updateAxes();
        turnAccum = 0;
        rotate(in, t, dt);
        bankAndRight(t, dt);
        glide(t, dt);
        ceiling(t);
        // Turn drag: speed lost for how far the path turned this step (like a wing's induced drag).
        float before = vel.len();
        if (t.turnDrag > 0 && turnAccum > 0) vel.scl((float) Math.exp(-t.turnDrag * turnAccum));
        turnShed = dt > 0 ? (before - vel.len()) / dt : 0f;

        // Drag, horizontal and vertical relative to local up.
        float vy = vel.dot(localUp);
        float h = (float) Math.exp(-t.dragH * dt), v = (float) Math.exp(-t.dragV * dt);
        vel.mulAdd(localUp, -vy).scl(h).mulAdd(localUp, vy * v);
        thrust(in, t, dt);   // after drag, as the mod adds it to vanilla's already-dragged velocity
        surge(t, dt);
        float altBefore = planet.seaHeight(pos), climbBefore = vel.dot(localUp);
        pos.mulAdd(vel, dt);

        // Follow the curve: turn the board and its path with local up as it moves over the globe,
        // so level stays level (otherwise straight flight climbs away from a curving ground).
        if (planet.isGlobe()) {
            planet.upAt(pos, newUp);
            if (t.followCurve) {
                // The rotation from old to new up, built with atan2: one step turns ~0.04 deg and
                // Quaternion.setFromCross's acos of a dot product that close to 1 is badly off in float.
                float sin = cross.set(localUp).crs(newUp).len();
                if (sin > 1e-9f) {
                    float angle = (float) Math.atan2(sin, localUp.dot(newUp));
                    q.setFromAxisRad(cross.scl(1f / sin), angle);
                    rot.mulLeft(q);
                    rot.nor();
                    vel.mul(q);
                }
                // Step along the surface: height changes only by the vertical speed, not by the
                // straight step drifting off the curve (above sea level: hills don't lift you).
                planet.pointAboveSea(newUp, altBefore + climbBefore * dt, pos);
            }
            localUp.set(newUp);
            updateAxes();
        }

        ground(t, dt);
        speed = vel.len();
        climbRate = vel.dot(localUp);
        altitude = planet.altitude(pos);
        pitchDeg = pitchAngle() * MathUtils.radDeg;
        rollDeg = rollAngle() * MathUtils.radDeg;
        slipDeg = speed > 1f ? (float) Math.toDegrees(Math.atan2(tmp.set(fwd).crs(vel).len(), fwd.dot(vel))) : 0f;
    }

    /** Player input: mouse roll/pitch momentum, mouse yaw, the A/D carve and its skid. */
    private void rotate(BoardInput in, Tunables t, float dt) {
        // Mouse adds angular momentum. The impulse is scaled so one pixel always ends up as
        // exactly `sens` degrees of rotation; damping only sets how long the motion smears.
        float damp = (float) Math.exp(-t.angularDamping * dt);
        float impulse = MathUtils.degRad * (1f - damp) / (damp * dt);
        float pitchSign = t.invertPitch ? -1f : 1f;
        rollVel += in.mouseDx * t.mouseRollSens * impulse;
        pitchVel += in.mouseDy * pitchSign * t.mousePitchSens * impulse;
        mouseYawVel += in.mouseDx * t.mouseYawSens * impulse;
        rollVel *= damp;
        pitchVel *= damp;
        mouseYawVel *= damp;

        rot.mulLeft(q.setFromAxisRad(fwd, rollVel * dt));
        rot.mulLeft(q.setFromAxisRad(right, pitchVel * dt));
        rot.nor();
        updateAxes();
        unEdgedUp();

        // Mouse X also swings the nose toward the mouse: a flat turn about local up, scaled by
        // how upright the board is so it goes the way the mouse went on screen upright or
        // inverted, and fades out at knife edge instead of dragging the nose up or down.
        if (mouseYawVel != 0f) {
            float upright = baseUp.dot(localUp);   // the mouse's own roll: the carve's lean doesn't weaken it
            q.setFromAxisRad(localUp, -mouseYawVel * upright * dt);   // negative = nose right
            rot.mulLeft(q);
            rot.nor();
            countRotation(localUp, mouseYawVel * upright * dt);
            vel.mul(q);   // a coordinated turn: the path turns with the nose, so it creates no slip
            updateAxes();
            unEdgedUp();
        }

        carve(in, t, dt);
        tailPush(in, t, dt);
    }

    /** baseUp, baseRight = the deck normal and right rail with the edge rolled back out. */
    private void unEdgedUp() {
        baseUp.set(up);
        baseRight.set(right);
        if (edge != 0f) {
            q.setFromAxisRad(fwd, -edge);
            baseUp.mul(q);
            baseRight.mul(q);
        }
    }

    /**
     * A/D carve, like a snowboard or a surfboard on its rail. The board tips onto its rail (`edge`,
     * a roll about the nose on top of the mouse roll, at edgeRate up to edgeMax, back off on
     * release), and the gripping rail turns nose and path together about the un-edged deck normal:
     * no slip, no nose drop, the turn builds as the edge goes in and unwinds as it comes out.
     * Faster = wider arc (carveRate x (100/speed)^carveWiden). The rail holds carveGrip x
     * (speed/100)^2 m/s^2 sideways; a carve asking more (a slow board) washes out, and the share it
     * could not hold goes to the tail push: the skid. A clean carve is charged carveDrag of its turn.
     */
    private void carve(BoardInput in, Tunables t, float dt) {
        float target = in.tail * t.edgeMax * MathUtils.degRad;
        float stepMax = t.edgeRate * MathUtils.degRad * dt;
        float next = edge + MathUtils.clamp(target - edge, -stepMax, stepMax);
        if (next != edge) {
            rot.mulLeft(q.setFromAxisRad(fwd, next - edge));   // + about the nose = right rail down
            rot.nor();
            edge = next;
            updateAxes();
        }
        float s = vel.len();
        if (t.carveRate <= 0f || t.edgeMax <= 0f || s <= 1f) { washout = 1f; return; }   // no carve: A/D is all skid
        washout = 0f;
        if (edge == 0f) return;
        // Math.sin, not MathUtils.sin: the lookup table gives exactly 0 for the tiny edge left as A and
        // D switch through zero, and 0/0 below was NaN (it blacked out the view).
        float lean = (float) (Math.sin(edge) / Math.sin(t.edgeMax * MathUtils.degRad));
        float want = t.carveRate * MathUtils.degRad * (float) Math.pow(100f / Math.max(s, 20f), t.carveWiden) * Math.abs(lean);
        if (!(want > 1e-6f)) return;                               // no turn to make (and no 0/0)
        float hold = t.carveGrip * (s / 100f) * (s / 100f) / s;   // rad/s the rail's grip can turn the path at
        float rate = Math.min(want, hold);
        if (in.tail != 0) washout = 1f - rate / want;
        float angle = Math.signum(edge) * rate * dt;              // + = right
        q.setFromAxisRad(baseUp, -angle);                          // negative about the deck normal = nose right
        rot.mulLeft(q);
        rot.nor();
        float before = turnAccum;
        countRotation(baseUp, angle);
        turnAccum = before + (turnAccum - before) * t.carveDrag;
        vel.mul(q);                                                // the rail grips: the path turns with the nose
        updateAxes();
        unEdgedUp();
    }

    /**
     * The A/D skid: what a carve's rail could not hold (washout; all of A/D with carveRate 0 or no
     * airflow) becomes a sideways push at the tail. It spins the board up rather than setting a turn rate, so
     * the spin builds, carries on after release and dies at tailSpinDamping; the board pivots
     * near the nose (yawPivot), so the tail is what swings out. Spin is about the deck normal, in
     * the board's own frame.
     */
    private void tailPush(BoardInput in, Tunables t, float dt) {
        // spin' = push - airAlign * (speed/100)^2 * sin(slip) - damping * spin. The airflow term
        // holds the tail at a slip angle instead of letting the push spin the board out; it is
        // weak when slow, so a slow board can still spin out. Stepped exactly for the damping part.
        float push = in.tail * washout * t.tailPush * MathUtils.degRad;   // only what the carve's rail could not hold
        float s = vel.len();
        if (s > 1f && t.airAlign > 0) {
            float q2 = (s / 100f) * (s / 100f);
            push -= t.airAlign * q2 * sinYawSlip();
        }
        if (t.tailSpinDamping > 0) {
            float top = push / t.tailSpinDamping;
            tailSpin = top + (tailSpin - top) * (float) Math.exp(-t.tailSpinDamping * dt);
        } else {
            tailSpin += push * dt;
        }
        if (Math.abs(tailSpin) < 1e-5f && in.tail == 0) { tailSpin = 0; return; }

        float arm = t.boardLength * 0.5f * t.yawPivot;   // pivot ahead of the centre
        nose.set(fwd).scl(arm).add(pos);
        // +angle about the deck normal turns the nose left, so nose-right is negative.
        rot.mulLeft(q.setFromAxisRad(baseUp, -tailSpin * dt));
        rot.nor();
        updateAxes();
        pos.set(fwd).scl(-arm).add(nose);
    }

    /** Adds the angle a rotation of `angle` about unit `axis` turns the velocity's direction through. */
    private void countRotation(Vector3 axis, float angle) {
        float s = vel.len();
        if (s < 1e-3f) return;
        turnAccum += Math.abs(angle) * cross.set(vel).scl(1f / s).crs(axis).len();
    }

    /** Angle, radians, between the velocity's direction now and unit direction `before`. */
    private float angleTo(Vector3 before) {
        float s = vel.len();
        if (s < 1e-3f) return 0f;
        // atan2 of |cross| and dot stays accurate for the tiny angles of one step (acos does not).
        cross.set(vel).scl(1f / s);
        float dot = before.dot(cross);
        float sin = cross.crs(before).len();
        return (float) Math.atan2(sin, dot);
    }

    /** sin of the slip in the board's yaw plane (without the carve's edge), + = nose right of the path. */
    private float sinYawSlip() {
        float s = vel.len();
        if (s < 1e-3f) return 0f;
        float vr = vel.dot(baseRight) / s, vf = vel.dot(fwd) / s;
        float len = (float) Math.sqrt(vr * vr + vf * vf);
        return len > 1e-4f ? -vr / len : 0f;
    }

    /** Top spin the tail push can reach with no airflow, rad/s. */
    public static float maxTailSpin(Tunables t) {
        return t.tailSpinDamping > 0 ? t.tailPush / t.tailSpinDamping * MathUtils.degRad : Float.MAX_VALUE;
    }

    /**
     * Do a Barrel Roll's banking: rolled, the nose turns toward the low rail at
     * K cos(pitch) sin(roll) and drops at K cos(pitch) (1 - cos(roll)), K = 1.5 * strength deg/s
     * (its 10 * strength formula times the 0.15 deg-per-unit look scale). Righting pulls the
     * roll back at 0.15 * 10 * strength * (r - r^3/3) deg/s, only inside the cutoff. Banking
     * fades with the roll rate (bankRollFade).
     */
    private void bankAndRight(Tunables t, float dt) {
        // The mouse's roll only: the carve's edge turns by its rail (carve), not by banking.
        float r = rollAngle() - edge;
        if (r > MathUtils.PI) r -= MathUtils.PI2; else if (r < -MathUtils.PI) r += MathUtils.PI2;
        float cosP = MathUtils.cos(pitchAngle());
        if (t.bankingStrength > 0) {
            float k = 1.5f * t.bankingStrength * MathUtils.degRad;
            // Ours: banking fades while the board is rolling fast, so a barrel roll keeps its
            // height and heading and a held bank turns as before: k / (1 + (rollRate / fade)^2).
            if (t.bankRollFade > 0) {
                float w = rollVel / (t.bankRollFade * MathUtils.degRad);
                k /= 1f + w * w;
            }
            // Right roll (r > 0) turns right: a negative angle about world up. Banking turns are
            // coordinated: the path turns with the nose, so they create no slip.
            q.setFromAxisRad(localUp, -k * cosP * MathUtils.sin(r) * dt);
            rot.mulLeft(q);
            countRotation(localUp, k * cosP * MathUtils.sin(r) * dt);
            vel.mul(q);
            hr.set(fwd).crs(localUp);                            // horizontal right
            if (hr.len2() > 1e-6f) {
                hr.nor();
                // A positive angle about the horizontal right raises the nose; banking lowers it.
                q.setFromAxisRad(hr, -k * cosP * (1f - MathUtils.cos(r)) * dt);
                rot.mulLeft(q);
                countRotation(hr, k * cosP * (1f - MathUtils.cos(r)) * dt);
                vel.mul(q);
            }
            rot.nor();
            updateAxes();
        }
        if (t.rightingStrength > 0 && Math.abs(r) < RIGHTING_CUTOFF) {
            float rate = 1.5f * t.rightingStrength * (r - r * r * r / 3f) * MathUtils.degRad;
            rot.mulLeft(q.setFromAxisRad(fwd, -rate * dt));     // negative about the nose undoes a right roll
            rot.nor();
            updateAxes();
        }
    }

    /** Gravity, vanilla elytra lift (scaled by liftScale), and the velocity following the nose. */
    private void glide(Tunables t, float dt) {
        float pitch = pitchAngle();
        float cos2 = MathUtils.cos(pitch);
        cos2 *= cos2;
        // Horizontal heading and speed relative to local up.
        hr.set(fwd).mulAdd(localUp, -fwd.dot(localUp));             // nose projected on the horizon
        float horizLook = hr.len();
        float horizSpeed = tmp.set(vel).mulAdd(localUp, -vel.dot(localUp)).len();
        float lift = t.liftScale;

        // Gravity, partly cancelled the flatter the board flies (vanilla lift).
        vel.mulAdd(localUp, t.gravity * (-1f + cos2 * t.glideLift * lift) * dt);

        if (t.follow3d) {
            // Point and fly: the velocity's direction turns toward the nose, keeping its speed.
            float s = vel.len();
            if (s > 1e-3f) {
                // Needs airflow: grip fades with the square of speed below followFullSpeed, so a
                // slow board drops until it has built speed, then pulls out.
                float grip = t.followFullSpeed > 0 ? Math.min(1f, s / t.followFullSpeed) : 1f;
                grip *= grip;
                // With grip, gravity only speeds the board up or slows it along its path; its
                // sideways pull is cancelled so the path does not sag below the nose.
                if (t.sagCancel > 0) {
                    tmp.set(vel).scl(1f / s);
                    float along = -t.gravity * tmp.dot(localUp);       // gravity . direction
                    // perpendicular part = g - dir * along, g = -localUp * gravity; cancel it.
                    float share = t.sagCancel * grip * dt;
                    vel.mulAdd(localUp, t.gravity * share).mulAdd(tmp, along * share);
                    s = vel.len();
                }
                // Slip across the deck (yaw plane) and through it (pitch plane) decay separately:
                // sideways at sideGrip (scaling with speed, like the side force of a slipping
                // board), up/down at headingFollow. Speed is kept: the path turns, it is not braked.
                // In the un-edged frame: decaying the two parts at different rates in the carve's
                // tilted frame would bend a flat skid up or down (it climbed 67 m in 4 s at 100 m/s).
                unEdgedUp();
                tmp.set(vel).scl(1f / s);
                dir0.set(tmp);
                float vf = tmp.dot(fwd), vr = tmp.dot(baseRight), vu = tmp.dot(baseUp);
                if (vf > 0.05f) {
                    vr *= (float) Math.exp(-t.sideGrip * (s / 100f) * grip * dt);
                    vu *= (float) Math.exp(-t.headingFollow * grip * dt);
                    vf = (float) Math.sqrt(Math.max(0f, 1f - vr * vr - vu * vu));
                    vel.set(fwd).scl(vf).mulAdd(baseRight, vr).mulAdd(baseUp, vu).scl(s);
                } else {
                    // Travelling sideways or backwards: just swing toward the nose.
                    float k = 1f - (float) Math.exp(-t.headingFollow * grip * dt);
                    tmp.lerp(fwd, k);
                    if (tmp.len2() < 1e-6f) tmp.set(fwd);
                    vel.set(tmp.nor()).scl(s);
                }
                turnAccum += angleTo(dir0);
            }
        }

        if (horizLook > 1e-4f && lift > 0) {
            hr.scl(1f / horizLook);                                  // unit horizontal heading
            // Falling: some of the sink speed becomes forward speed.
            float vy = vel.dot(localUp);
            if (vy < 0) {
                float gain = -vy * (1f - (float) Math.exp(-t.sinkToSpeed * lift * cos2 * dt));
                vel.mulAdd(localUp, gain).mulAdd(hr, gain);
            }
            // Nose up: horizontal speed is spent to climb, at a 3.2x exchange.
            if (pitch > 0) {
                float climb = horizSpeed * MathUtils.sin(pitch) * t.climbCost * lift * dt;
                vel.mulAdd(localUp, climb * t.climbGain).mulAdd(hr, -climb);
            }
            hr.scl(horizLook);                                       // restore for the block below
        }
        if (!t.follow3d && horizLook > 1e-4f) {
            // Vanilla: horizontal velocity blends toward the heading at the old horizontal speed.
            hr.scl(1f / horizLook);
            float k = 1f - (float) Math.exp(-t.headingFollow * dt);
            float sv = vel.len();
            if (sv > 1e-3f) dir0.set(vel).scl(1f / sv);
            tmp.set(vel).mulAdd(localUp, -vel.dot(localUp));         // current horizontal velocity
            vel.mulAdd(hr, horizSpeed * k).mulAdd(tmp, -k);
            if (sv > 1e-3f) turnAccum += angleTo(dir0);
        }
    }

    /**
     * The ceiling (thin air), in the dogfight modes only (free flight and races keep the open sky,
     * the globe's atmosphere seen from altitude): from ceilingBand below `ceiling` the steepest climb the air holds
     * tapers from 90 deg to level at the ceiling, and past it to an 18 deg descent. A board
     * climbing steeper than that has its nose and path turned down together (no slip), so it is a
     * turn like any other and turn drag charges it: a vertical climb into the band levels off by
     * the ceiling, losing about a third of its speed. Level flight and dives are untouched.
     */
    private void ceiling(Tunables t) {
        if (t.ceiling <= 0f || !t.dogfight) return;
        float band = Math.max(1f, t.ceilingBand);
        float s = (planet.seaHeight(pos) - (t.ceiling - band)) / band;   // above sea level, not the hills
        float sp = vel.len();
        if (s <= 0f || sp < 1e-3f) return;
        float vy = vel.dot(localUp);
        float climb = MathUtils.atan2(vy, tmp.set(vel).mulAdd(localUp, -vy).len());
        float excess = climb - MathUtils.HALF_PI * (1f - Math.min(s, 1.2f));
        if (excess <= 0f) return;
        hr.set(vel).crs(localUp);                                // right of the path, horizontal
        if (hr.len2() < 1e-6f * sp * sp) hr.set(right);
        hr.nor();
        q.setFromAxisRad(hr, -excess);                           // a positive angle about it raises the path
        rot.mulLeft(q);
        rot.nor();
        vel.mul(q);
        turnAccum += excess;
        updateAxes();
    }

    /**
     * Flew through ring `id` (any int naming it; each ring boosts a board once per pass: the same
     * ring again within 1 s gives nothing, and turning back to it costs far more in turn drag).
     * Returns true if it started a boost.
     */
    public boolean boostThrough(int id, Tunables t) {
        if (t.ringBoost <= 0 || t.ringBoostTime <= 0) return false;
        if (id == boostRing && sinceBoost < 1f) return false;
        boostRing = id;
        sinceBoost = 0f;
        boostLeft = t.ringBoostTime;
        return true;
    }

    /** The ring boost's surge: ringBoost / ringBoostTime m/s^2 along the path, never past the cap. */
    private void surge(Tunables t, float dt) {
        sinceBoost += dt;
        if (boostLeft <= 0f) return;
        float s = vel.len(), cap = t.ringBoostCap * t.maxThrust;
        float add = Math.min(t.ringBoost / t.ringBoostTime * Math.min(dt, boostLeft), cap - s);
        boostLeft = Math.max(0f, boostLeft - dt);
        if (add > 0f && s > 1e-3f) vel.scl((s + add) / s);
    }

    /** Do a Barrel Roll's thrust: full acceleration from rest, fading to nothing at maxThrust. */
    private void thrust(BoardInput in, Tunables t, float dt) {
        if (!in.thrust || t.maxThrust <= 0) return;
        float s = vel.len() * Math.signum(fwd.dot(vel));
        float increase = Math.max(t.maxThrust - s, 0f) / t.maxThrust;
        vel.mulAdd(fwd, t.thrustAccel * increase * dt);
    }

    /**
     * The ground, flat or a hillside: speed into its face (along the drawn triangle's normal) over
     * crashSpeed crashes, anything less slides along it with friction. So a slope stops you like the
     * floor does: level at 100 m/s, a rise steeper than asin(15/100) = 8.6 deg is a crash, a
     * gentler one lifts you over it; at 320 m/s cruise the limit is 2.7 deg.
     */
    private void ground(Tunables t, float dt) {
        onGround = false;
        float alt = planet.altitude(pos);
        if (alt < GROUND_CLEARANCE) {
            planet.groundNormal(pos, groundN);
            float vn = vel.dot(groundN);
            if (-vn > t.crashSpeed) {
                crashed = true;
            } else {
                onGround = true;
                pos.mulAdd(localUp, GROUND_CLEARANCE - alt);
                if (vn < 0) vel.mulAdd(groundN, -vn);
                vel.scl((float) Math.exp(-t.groundFriction * dt));
            }
        }
    }

    private final Vector3 groundN = new Vector3();
}
