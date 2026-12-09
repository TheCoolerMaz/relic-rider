package relicrider;

/** Mouse movement in pixels since the last call (+x right, +y down), supplied by each backend. */
public interface MouseMotion {
    float takeX();
    float takeY();

    /** True if the backend grabs the mouse itself on click (the web build, for raw pointer lock). */
    default boolean grabsOnClick() { return false; }

    /** Each frame: whether a click on the page may grab the pointer now (web: not on a menu row that keeps the menu open). */
    default void allowGrab(boolean allowed) { }

    /** Which kind of motion the deltas are right now, for the HUD (raw device counts or accelerated). */
    default String mode() { return ""; }

    /** True when the deltas are raw device counts; the web build reports false if raw lock was refused. */
    default boolean isRaw() { return true; }

    /**
     * Called once the pointer grab was lost in flight: true when the player let it go with Esc (web: the browser
     * keeps the Esc key from the page and just drops the lock), false for a lost focus (a tab switch, alt-tab).
     */
    default boolean lockLostToEsc() { return false; }

    /** F8: switch between raw and accelerated motion, to compare the two on the HUD readout. */
    default void toggleRaw() { }

    /** Where the readout is logged when R or F8 resets it (scripts/mouse_probe.py reads it). */
    default void report(String line) { System.out.println("[RelicRider] " + line); }
}
