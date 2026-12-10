package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Json;

/** assets/tunables.json, read with the capture runs' overrides (-Pplanet, -PspawnAlt, -Pdogfight, -Prace, -Ppursuit). */
final class TunablesFile {
    /** The text of the last tunables.json that parsed: a level's numbers are never kept past a bad or missing file. */
    private String lastGood;

    /** tunables.json with the capture runs' overrides, or null if there is no file. Throws on a bad file. */
    Tunables read() {
        FileHandle f = Gdx.files.internal("tunables.json");
        if (!f.exists()) return null;
        String text = f.readString("UTF-8");
        Tunables read = parse(text);
        lastGood = text;
        return read;
    }

    /** Fresh, unmodified numbers: the last good file, or the code defaults. */
    Tunables lastGood() {
        return lastGood != null ? parse(lastGood) : new Tunables();
    }

    private static Tunables parse(String text) {
        Json json = new Json();
        json.setIgnoreUnknownFields(true);
        Tunables tunables = json.fromJson(Tunables.class, text);
        String planetOverride = System.getProperty("relicrider.planetRadius");   // capture runs: -Pplanet=<radius>
        if (planetOverride != null) tunables.planetRadius = Float.parseFloat(planetOverride);
        String altOverride = System.getProperty("relicrider.spawnAlt");   // capture runs: -PspawnAlt=<m>
        if (altOverride != null) tunables.spawnAltitude = Float.parseFloat(altOverride);
        String dogfightOverride = System.getProperty("relicrider.dogfight");   // capture runs: -Pdogfight=true
        if (dogfightOverride != null) tunables.dogfight = Boolean.parseBoolean(dogfightOverride);
        String raceOverride = System.getProperty("relicrider.race");   // capture runs: -Prace=true
        if (raceOverride != null) { tunables.race = Boolean.parseBoolean(raceOverride); if (tunables.race) tunables.dogfight = false; }
        String pursuitOverride = System.getProperty("relicrider.pursuit");   // capture runs: -Ppursuit=true
        if (pursuitOverride != null) { tunables.pursuit = Boolean.parseBoolean(pursuitOverride); tunables.dogfight |= tunables.pursuit; }
        return tunables;
    }
}
