package skysurf;

/**
 * What the board is flying: picked in the main menu. tunables.json's race and dogfight keys give
 * the mode the game boots into; the menu's pick then wins until the file's keys change (F5).
 */
public enum GameMode {
    FREE("Free flight", "No goal: fly the globe and carve round the pillars"),
    RACE("Race", "Timed laps through 20 gates, against your best lap's ghost"),
    DOGFIGHT("Dogfight", "Pop the balloons, then six flak turrets that glow, then fire");

    public final String label, blurb;

    GameMode(String label, String blurb) {
        this.label = label;
        this.blurb = blurb;
    }

    /** Set the tunables' mode switches to this mode. */
    public void apply(Tunables t) {
        t.race = this == RACE;
        t.dogfight = this == DOGFIGHT;
    }

    /** The mode the tunables describe (dogfight wins when both switches are on). */
    public static GameMode of(Tunables t) {
        return t.dogfight ? DOGFIGHT : t.race ? RACE : FREE;
    }
}
