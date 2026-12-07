package skysurf;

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

    // Read-outs for the HUD
    public float speed, pitchDeg, rollDeg, climbRate, slipDeg;
    public boolean onGround, crashed;

    public final Vector3 fwd = new Vector3(), up = new Vector3(), right = new Vector3();
    private final Vector3 tmp = new Vector3(), nose = new Vector3(), dir0 = new Vector3(), cross = new Vector3();
    private float turnAccum;        // radians the path turned this step (gravity excluded), for turn drag
    private final Quaternion q = new Quaternion();

    public void reset(Tunables t) {
        pos.set(0, t.spawnAltitude, 0);
        rot.idt();
        vel.set(0, 0, -t.spawnSpeed);
        rollVel = pitchVel = mouseYawVel = 0;
        tailSpin = 0;
        crashed = onGround = false;
        updateAxes();
    }

    public void updateAxes() {
        fwd.set(0, 0, -1).mul(rot);
        up.set(0, 1, 0).mul(rot);
        right.set(1, 0, 0).mul(rot);
    }

    /** Roll about the nose relative to upright, radians, + = right rail down. */
    public float rollAngle() {
        return MathUtils.atan2(-right.y, up.y);
    }

    /** Nose angle above the horizon, radians. */
    public float pitchAngle() {
        return (float) Math.asin(MathUtils.clamp(fwd.y, -1f, 1f));
    }

    public void step(BoardInput in, Tunables t, float dt) {
        updateAxes();
        turnAccum = 0;
        rotate(in, t, dt);
        bankAndRight(t, dt);
        glide(t, dt);
        // Turn drag: speed lost for how far the path turned this step (like a wing's induced drag).
        if (t.turnDrag > 0 && turnAccum > 0) vel.scl((float) Math.exp(-t.turnDrag * turnAccum));

        float h = (float) Math.exp(-t.dragH * dt);
        vel.x *= h;
        vel.z *= h;
        vel.y *= (float) Math.exp(-t.dragV * dt);
        thrust(in, t, dt);   // after drag, as the mod adds it to vanilla's already-dragged velocity
        pos.mulAdd(vel, dt);

        ground(t, dt);
        speed = vel.len();
        climbRate = vel.y;
        pitchDeg = pitchAngle() * MathUtils.radDeg;
        rollDeg = rollAngle() * MathUtils.radDeg;
        slipDeg = speed > 1f ? (float) Math.toDegrees(Math.acos(MathUtils.clamp(fwd.dot(vel) / speed, -1f, 1f))) : 0f;
    }

    /** Player input: mouse roll/pitch momentum, A/D swinging the board around its nose. */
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

        // Mouse X also swings the nose toward the mouse: a flat turn about world up, scaled by
        // up.y so it goes the way the mouse went on screen upright or inverted, and fades out at
        // knife edge instead of dragging the nose up or down.
        if (mouseYawVel != 0f) {
            q.setFromAxisRad(Vector3.Y, -mouseYawVel * up.y * dt);   // negative = nose right
            rot.mulLeft(q);
            rot.nor();
            countRotation(Vector3.Y, mouseYawVel * up.y * dt);
            vel.mul(q);   // a coordinated turn: the path turns with the nose, so it creates no slip
            updateAxes();
        }

        tailPush(in, t, dt);
    }

    /**
     * A/D: a sideways push at the tail. It spins the board up rather than setting a turn rate, so
     * the spin builds, carries on after release and dies at tailSpinDamping; the board pivots
     * near the nose (yawPivot), so the tail is what swings out. Spin is about the deck normal, in
     * the board's own frame.
     */
    private void tailPush(BoardInput in, Tunables t, float dt) {
        // spin' = push - airAlign * (speed/100)^2 * sin(slip) - damping * spin. The airflow term
        // holds the tail at a slip angle instead of letting the push spin the board out; it is
        // weak when slow, so a slow board can still spin out. Stepped exactly for the damping part.
        float push = in.tail * t.tailPush * MathUtils.degRad;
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
        rot.mulLeft(q.setFromAxisRad(up, -tailSpin * dt));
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

    /** sin of the slip in the board's yaw plane, + = nose right of the path. */
    public float sinYawSlip() {
        float s = vel.len();
        if (s < 1e-3f) return 0f;
        float vr = vel.dot(right) / s, vf = vel.dot(fwd) / s;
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
     * roll back at 0.15 * 10 * strength * (r - r^3/3) deg/s, only inside the cutoff.
     */
    private void bankAndRight(Tunables t, float dt) {
        float r = rollAngle();
        float cosP = MathUtils.cos(pitchAngle());
        if (t.bankingStrength > 0) {
            float k = 1.5f * t.bankingStrength * MathUtils.degRad;
            // Right roll (r > 0) turns right: a negative angle about world up. Banking turns are
            // coordinated: the path turns with the nose, so they create no slip.
            q.setFromAxisRad(Vector3.Y, -k * cosP * MathUtils.sin(r) * dt);
            rot.mulLeft(q);
            countRotation(Vector3.Y, k * cosP * MathUtils.sin(r) * dt);
            vel.mul(q);
            tmp.set(fwd).crs(Vector3.Y);                         // horizontal right
            if (tmp.len2() > 1e-6f) {
                tmp.nor();
                // A positive angle about the horizontal right raises the nose; banking lowers it.
                q.setFromAxisRad(tmp, -k * cosP * (1f - MathUtils.cos(r)) * dt);
                rot.mulLeft(q);
                countRotation(tmp, k * cosP * (1f - MathUtils.cos(r)) * dt);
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
        float horizLook = (float) Math.sqrt(fwd.x * fwd.x + fwd.z * fwd.z);
        float horizSpeed = (float) Math.sqrt(vel.x * vel.x + vel.z * vel.z);
        float lift = t.liftScale;

        // Gravity, partly cancelled the flatter the board flies (vanilla lift).
        vel.y += t.gravity * (-1f + cos2 * t.glideLift * lift) * dt;

        if (t.follow3d) {
            // Point and fly: the velocity's direction turns toward the nose, keeping its speed,
            // so turns cost nothing and only gravity, drag and thrust change the speed.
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
                    float along = -t.gravity * tmp.y;                 // gravity . direction
                    // perpendicular part = g - dir * along; cancel it: vel -= perp * dt * share
                    float share = t.sagCancel * grip * dt;
                    vel.x -= (0f - tmp.x * along) * share;
                    vel.y -= (-t.gravity - tmp.y * along) * share;
                    vel.z -= (0f - tmp.z * along) * share;
                    s = vel.len();
                }
                // Slip across the deck (yaw plane) and through it (pitch plane) decay separately:
                // sideways at sideGrip (scaling with speed, like the side force of a slipping
                // board), up/down at headingFollow. Speed is kept: the path turns, it is not braked.
                tmp.set(vel).scl(1f / s);
                dir0.set(tmp);
                float vf = tmp.dot(fwd), vr = tmp.dot(right), vu = tmp.dot(up);
                if (vf > 0.05f) {
                    vr *= (float) Math.exp(-t.sideGrip * (s / 100f) * grip * dt);
                    vu *= (float) Math.exp(-t.headingFollow * grip * dt);
                    vf = (float) Math.sqrt(Math.max(0f, 1f - vr * vr - vu * vu));
                    vel.set(fwd).scl(vf).mulAdd(right, vr).mulAdd(up, vu).scl(s);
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
            float lx = fwd.x / horizLook, lz = fwd.z / horizLook;   // horizontal heading

            // Falling: some of the sink speed becomes forward speed.
            if (vel.y < 0) {
                float gain = -vel.y * (1f - (float) Math.exp(-t.sinkToSpeed * lift * cos2 * dt));
                vel.y += gain;
                vel.x += lx * gain;
                vel.z += lz * gain;
            }
            // Nose up: horizontal speed is spent to climb, at a 3.2x exchange.
            if (pitch > 0) {
                float climb = horizSpeed * MathUtils.sin(pitch) * t.climbCost * lift * dt;
                vel.y += climb * t.climbGain;
                vel.x -= lx * climb;
                vel.z -= lz * climb;
            }
        }
        if (!t.follow3d && horizLook > 1e-4f) {
            // Vanilla: horizontal velocity blends toward the heading at the old horizontal speed.
            float lx = fwd.x / horizLook, lz = fwd.z / horizLook;
            float k = 1f - (float) Math.exp(-t.headingFollow * dt);
            float sv = vel.len();
            if (sv > 1e-3f) dir0.set(vel).scl(1f / sv);
            vel.x += (lx * horizSpeed - vel.x) * k;
            vel.z += (lz * horizSpeed - vel.z) * k;
            if (sv > 1e-3f) turnAccum += angleTo(dir0);
        }
    }

    /** Do a Barrel Roll's thrust: full acceleration from rest, fading to nothing at maxThrust. */
    private void thrust(BoardInput in, Tunables t, float dt) {
        if (!in.thrust || t.maxThrust <= 0) return;
        float s = vel.len() * Math.signum(fwd.dot(vel));
        float increase = Math.max(t.maxThrust - s, 0f) / t.maxThrust;
        vel.mulAdd(fwd, t.thrustAccel * increase * dt);
    }

    private void ground(Tunables t, float dt) {
        onGround = false;
        if (pos.y < GROUND_CLEARANCE) {
            if (-vel.y > t.crashSpeed) {
                crashed = true;
            } else {
                onGround = true;
                pos.y = GROUND_CLEARANCE;
                if (vel.y < 0) vel.y = 0;
                vel.scl((float) Math.exp(-t.groundFriction * dt));
            }
        }
    }
}
