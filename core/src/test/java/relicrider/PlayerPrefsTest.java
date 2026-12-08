package relicrider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.badlogic.gdx.Preferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

/** The Sky Surf -> Relic Rider rename keeps a player's settings and campaign progress. */
public class PlayerPrefsTest {
    /** A Preferences backed by a map: only get(), put(Map) and flush() are used by PlayerPrefs. */
    @SuppressWarnings("unchecked")
    private static Preferences store(Map<String, Object> map) {
        return (Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(), new Class<?>[] {Preferences.class},
            (proxy, m, args) -> {
                switch (m.getName()) {
                    case "get": return new HashMap<>(map);
                    case "put": map.putAll((Map<String, Object>) args[0]); return proxy;
                    case "flush": return null;
                    default: throw new UnsupportedOperationException(m.getName());
                }
            });
    }

    @Test
    public void oldSettingsMoveIntoAnEmptyStore() {
        Map<String, Object> old = new HashMap<>();
        old.put("levelsUnlocked", 4);
        old.put("look", "ember");
        Map<String, Object> fresh = new HashMap<>();
        assertTrue(PlayerPrefs.adopt(store(fresh), store(old)));
        assertEquals(old, fresh);
    }

    @Test
    public void settingsUnderTheNewNameAreNeverOverwritten() {
        Map<String, Object> old = new HashMap<>();
        old.put("levelsUnlocked", 4);
        Map<String, Object> fresh = new HashMap<>();
        fresh.put("levelsUnlocked", 7);
        assertFalse(PlayerPrefs.adopt(store(fresh), store(old)));
        assertEquals(7, fresh.get("levelsUnlocked"));
    }

    @Test
    public void nothingToAdoptLeavesTheStoreEmpty() {
        Map<String, Object> fresh = new HashMap<>();
        assertFalse(PlayerPrefs.adopt(store(fresh), store(new HashMap<>())));
        assertTrue(fresh.isEmpty());
    }
}
