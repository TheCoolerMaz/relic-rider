package skysurf;

/** Input for one simulation step. Mouse deltas are pixels (distances, never scaled by dt). */
public final class BoardInput {
    public boolean thrust;
    public int tail;          // +1 = D (pushes the tail left: nose right), -1 = A, 0 = neither
    public float mouseDx;     // + = right
    public float mouseDy;     // + = up on screen

    public BoardInput clear() {
        thrust = false; tail = 0; mouseDx = 0; mouseDy = 0;
        return this;
    }
}
