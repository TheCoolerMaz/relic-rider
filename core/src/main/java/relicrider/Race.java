package relicrider;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.FloatArray;

/**
 * Lap timing over a RaceTrack: gates in order, gate 0 starts and finishes a lap. Records the
 * board's pose every step of a lap so the best lap can be replayed as a ghost. Plain maths.
 */
public final class Race {
    public static final int POSE = 7;   // x, y, z, qx, qy, qz, qw per step

    public final RaceTrack track;
    public int next;                    // index of the gate to fly through next
    public int lastPassed = -1;         // for respawns; -1 = none yet this run
    public boolean timing;              // a lap is in progress
    public float lapStart, lastLap = -1, bestLap = -1;
    public int laps;
    public final FloatArray recording = new FloatArray(), bestGhost = new FloatArray();

    public Race(RaceTrack track) { this.track = track; }

    /** Back to the start: no lap running, no laps flown (a level counts them); best lap, last lap and ghost kept. */
    public void restart() {
        laps = 0;
        next = 0;
        lastPassed = -1;
        timing = false;
        recording.clear();
    }

    /**
     * Call after each step with where the board was and is. Returns a message when something
     * happened (lap started, lap done, gate passed), otherwise null.
     */
    public String update(Vector3 from, Vector3 to, Quaternion rot, float time) {
        if (timing) recording.addAll(to.x, to.y, to.z, rot.x, rot.y, rot.z, rot.w);
        RaceTrack.Gate g = track.gates.get(next);
        if (!track.crosses(g, from, to)) return null;
        lastPassed = next;
        if (next == 0) {
            String msg;
            if (timing) {
                lastLap = time - lapStart;
                laps++;
                boolean best = bestLap < 0 || lastLap < bestLap;
                if (best) {
                    bestLap = lastLap;
                    bestGhost.clear();
                    bestGhost.addAll(recording);
                }
                msg = String.format(java.util.Locale.ROOT, "lap %.2f s%s", lastLap, best ? "  BEST" : "");
            } else {
                msg = "go!";
            }
            timing = true;
            lapStart = time;
            recording.clear();
            next = 1;
            return msg;
        }
        next = (next + 1) % track.gates.size;
        return null;
    }

    /** Seconds into the current lap. */
    public float lapTime(float time) { return timing ? time - lapStart : 0f; }

    /** Pose of the best lap's ghost `step` steps into a lap; false if there is none or it has ended. */
    public boolean ghostPose(int step, Vector3 pos, Quaternion rot) {
        int i = step * POSE;
        if (bestGhost.size == 0 || i + POSE > bestGhost.size) return false;
        float[] v = bestGhost.items;
        pos.set(v[i], v[i + 1], v[i + 2]);
        rot.set(v[i + 3], v[i + 4], v[i + 5], v[i + 6]);
        return true;
    }
}
