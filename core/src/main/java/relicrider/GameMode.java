package relicrider;

/**
 * What the board is flying: the menu offers RACE (as "Free flight") and the campaign's levels fly the rest. tunables.json's race and dogfight keys give
 * the mode the game boots into; the menu's pick then wins until the file's keys change (F5).
 */
public enum GameMode {
    /** No goal; reached only from tunables.json (race and dogfight false) and captures, not the menu. */
    FREE("Open sky", "No goal: fly the globe and carve round the pillars"),
    /** The menu's one mode besides the campaign, shown as "Free flight" (designer, 2026-12-07). */
    RACE("Free flight", "Laps through 20 gates at your own pace, against your best lap's ghost"),
    DOGFIGHT("Dogfight", "Pop the balloons, then six flak turrets that glow, then fire"),
    PURSUIT("Pursuers", "Waves of 1, 2, then 3 faster boards hunt you: out-turn them");

    public final String label, blurb;

    GameMode(String label, String blurb) {
        this.label = label;
        this.blurb = blurb;
    }

    /** Set the tunables' mode switches to this mode. */
    public void apply(Tunables t) {
        t.race = this == RACE;
        t.dogfight = this == DOGFIGHT || this == PURSUIT;
        t.pursuit = this == PURSUIT;
    }

    /** The mode the tunables describe (dogfight wins over race; pursuit is a kind of dogfight). */
    public static GameMode of(Tunables t) {
        return t.dogfight ? (t.pursuit ? PURSUIT : DOGFIGHT) : t.race ? RACE : FREE;
    }
}
