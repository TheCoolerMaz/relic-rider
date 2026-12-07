package skysurf;

/** Mouse movement in pixels since the last call (+x right, +y down), supplied by each backend. */
public interface MouseMotion {
    float takeX();
    float takeY();

    /** True if the backend grabs the mouse itself on click (the web build, for raw pointer lock). */
    default boolean grabsOnClick() { return false; }
}
