package skysurf;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/**
 * The flying surfboard. Local axes: nose = -Z, deck normal = +Y, right rail = +X.
 * Plain maths only (no Gdx.* calls) so it runs in unit tests.
 */
public final class FlightModel {
    public static final float GROUND_CLEARANCE = 0.3f;

    public final Vector3 pos = new Vector3();
    public final Vector3 vel = new Vector3();
    public final Quaternion rot = new Quaternion();
    public float rollVel, pitchVel; // rad/s about the nose axis and the rail axis

    // Read-outs for the HUD
    public float speed, aoaDeg, deckAccel;
    public boolean stalled, onGround, crashed;

    public final Vector3 fwd = new Vector3(), up = new Vector3(), right = new Vector3();
    private final Vector3 acc = new Vector3(), tmp = new Vector3(), nose = new Vector3();
    private final Quaternion q = new Quaternion();

    public void reset(Tunables t) {
        pos.set(0, t.spawnAltitude, 0);
        rot.idt();
        vel.set(0, 0, -t.spawnSpeed);
        rollVel = pitchVel = 0;
        crashed = onGround = stalled = false;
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

    public void step(BoardInput in, Tunables t, float dt) {
        updateAxes();

        // --- Rotation ---------------------------------------------------------------
        // Mouse adds angular momentum. The impulse is scaled so one pixel always ends up as
        // exactly `sens` degrees of rotation; damping only sets how long the motion smears.
        float damp = (float) Math.exp(-t.angularDamping * dt);
        float impulse = MathUtils.degRad * (1f - damp) / (damp * dt);
        float pitchSign = t.invertPitch ? -1f : 1f;
        rollVel += in.mouseDx * t.mouseRollSens * impulse;
        pitchVel += in.mouseDy * pitchSign * t.mousePitchSens * impulse;

        // Self-level toward upright from any roll angle (-180..180, + = rolled right), so
        // it resists the first half of a barrel roll and helps the second half finish.
        rollVel -= t.selfLevel * rollAngle() * dt;

        rollVel *= damp;
        pitchVel *= damp;

        rot.mulLeft(q.setFromAxisRad(fwd, rollVel * dt));
        rot.mulLeft(q.setFromAxisRad(right, pitchVel * dt));
        rot.nor();
        updateAxes();

        // Fin: yaws the nose toward the direction of travel across the deck, like a
        // surfboard fin or a plane's tail, so banked turns carry the board round.
        if (t.finStrength > 0) {
            tmp.set(up).scl(-vel.dot(up)).add(vel);               // velocity in the deck plane
            float vDeck = tmp.len();
            if (vDeck > 1f) {
                tmp.scl(1f / vDeck);
                float err = MathUtils.atan2(nose.set(fwd).crs(tmp).dot(up), fwd.dot(tmp));
                float grip = Math.min(1f, vDeck / 10f);           // fins need flow to bite
                float yaw = err * (1f - (float) Math.exp(-t.finStrength * grip * dt));
                rot.mulLeft(q.setFromAxisRad(up, yaw));
                rot.nor();
                updateAxes();
            }
        }

        // A/D push the tail sideways: the board swings around its nose.
        if (in.tail != 0) {
            float half = t.boardLength * 0.5f;
            nose.set(fwd).scl(half).add(pos);
            // +angle about the deck normal turns the nose left, so D (+1) uses a negative angle.
            rot.mulLeft(q.setFromAxisRad(up, -in.tail * t.tailYawRate * MathUtils.degRad * dt));
            rot.nor();
            updateAxes();
            pos.set(fwd).scl(-half).add(nose);
        }

        // --- Forces -----------------------------------------------------------------
        acc.set(0, -t.gravity, 0);
        if (in.thrust) acc.mulAdd(fwd, t.thrust);

        speed = vel.len();
        deckAccel = 0;
        aoaDeg = 0;
        stalled = false;
        if (speed > 1e-3f) {
            tmp.set(vel).scl(1f / speed);                         // velocity direction
            float sinAoa = MathUtils.clamp(-tmp.dot(up), -1f, 1f); // >0 = air hits the underside
            float aoa = (float) Math.asin(sinAoa);
            float absAoa = Math.abs(aoa);
            float stall = t.stallAoa * MathUtils.degRad;
            float curve;
            if (absAoa <= stall) {
                curve = (float) Math.sin(absAoa);
            } else {
                curve = (float) Math.sin(stall) * t.stallLiftFrac;
                stalled = true;
            }
            deckAccel = Math.signum(aoa) * t.liftCoeff * speed * speed * curve;
            acc.mulAdd(up, deckAccel);
            aoaDeg = aoa * MathUtils.radDeg;

            acc.mulAdd(tmp, -t.dragCoeff * speed * speed);

            // Sideways motion is resisted hard (the rails bite); clamp so it never overshoots.
            float vSide = vel.dot(right);
            float sideAcc = t.sideslipDrag * vSide * Math.abs(vSide);
            float maxSide = Math.abs(vSide) / dt;
            sideAcc = MathUtils.clamp(sideAcc, -maxSide, maxSide);
            acc.mulAdd(right, -sideAcc);
        }

        vel.mulAdd(acc, dt);
        pos.mulAdd(vel, dt);

        // --- Ground -----------------------------------------------------------------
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
        speed = vel.len();
    }
}
