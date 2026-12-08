package relicrider;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Preferences;

/** The player's own settings and campaign progress, kept by libGDX Preferences under {@link #NAME}. */
final class PlayerPrefs {
    static final String NAME = "relic-rider";
    /** The game was called Sky Surf until 2026-12-07; its players' settings sit under this name. */
    static final String OLD_NAME = "sky-surf";

    private PlayerPrefs() {}

    static Preferences open(Application app) {
        Preferences prefs = app.getPreferences(NAME);
        adopt(prefs, app.getPreferences(OLD_NAME));
        return prefs;
    }

    /** Copies the old name's entries into a still-empty store, so the rename keeps progress. */
    static boolean adopt(Preferences prefs, Preferences old) {
        if (!prefs.get().isEmpty() || old.get().isEmpty()) return false;
        prefs.put(old.get());
        prefs.flush();
        return true;
    }
}
