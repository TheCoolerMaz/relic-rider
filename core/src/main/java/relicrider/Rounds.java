package relicrider;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/** Pooled projectiles: the player's rounds, the turrets' flak shells and the pursuers' rounds. Plain data. */
public final class Rounds {
    public static final int PLAYER = 0, FLAK = 1, ENEMY = 2;

    public static final class Round {
        public final Vector3 pos = new Vector3(), prev = new Vector3(), vel = new Vector3();
        public final Vector3 origin = new Vector3();   // where it was fired from (the hit arrow points there)
        public int kind;
        public float life;   // seconds left (player rounds)
        public float fuse;   // seconds until it bursts (flak)
    }

    public final Array<Round> live = new Array<>(false, 64);
    private final Array<Round> free = new Array<>(false, 64);

    public Round spawn(int kind, Vector3 pos, Vector3 vel) {
        Round r = free.size > 0 ? free.pop() : new Round();
        r.kind = kind;
        r.pos.set(pos);
        r.prev.set(pos);
        r.origin.set(pos);
        r.vel.set(vel);
        r.life = r.fuse = 0;
        live.add(r);
        return r;
    }

    /** Remove the round at index i (order is not kept). */
    public void release(int i) { free.add(live.removeIndex(i)); }

    public void clear() {
        free.addAll(live);
        live.clear();
    }
}
