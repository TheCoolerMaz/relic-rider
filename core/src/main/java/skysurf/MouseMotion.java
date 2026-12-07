package skysurf;

/** Mouse movement in pixels since the last call (+x right, +y down), supplied by each backend. */
public interface MouseMotion {
    float takeX();
    float takeY();
}
