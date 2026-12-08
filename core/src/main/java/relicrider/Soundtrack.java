package relicrider;

/**
 * Which music track plays and how loud, as the game moves between the boot menu and its looks.
 * Pure: {@code RelicRiderGame.updateMusic} turns its answers into libGDX {@code Music} calls.
 *
 * <p>Every place opens with its own track: the boot menu with {@link #MENU}, a flight with its
 * look's ({@link #forLook}). Moving to a place with another track fades the playing one out over
 * {@link #FADE_OUT} s and starts the new one from its top; a place with the same track (a restarted
 * level, the next level in the same look, Esc and back) leaves it playing. A track that ends moves
 * on to the next in {@link #TRACKS}, so a long free flight is not one track on repeat. While the
 * flight is paused behind the menu the music dips by {@link #PAUSE_DB}.
 *
 * <p>The files (assets/music) are the designer's five tracks of 2026-12-08, encoded to OGG Vorbis
 * q4 with a plain gain to -16 LUFS each, so one {@code musicDb} tunable sets them all.
 */
public final class Soundtrack {
    public static final String[] TRACKS = {
            "music/red-star-orbit.ogg",       // 0: the boot menu's high, level demo flight; Ember's red sun
            "music/snowboard-mix.ogg",        // 1: Day
            "music/arpeggiated-abyss.ogg",    // 2: Relic
            "music/concrete-jungle.ogg",      // 3: Bronze
            "music/dark-minimal-techno.ogg",  // 4: Eclipse
    };
    public static final int MENU = 0;

    /**
     * Makes a track's file readable before its stream is opened. Desktop reads it straight from
     * disk; the web build preloads every asset before it starts, so its music is left out of that
     * and fetched here, in the background, only when a track is first wanted.
     */
    public interface Fetch { void fetch(String path, Runnable ready); }
    public static final Fetch ON_DISK = (path, ready) -> ready.run();
    public static final float FADE_OUT = 1.5f, FADE_IN = 0.3f;
    public static final float PAUSE_DB = -8f, DUCK_TIME = 0.25f;

    /** The track a flight in look t opens with. */
    public static int forLook(Theme t) {
        if (t == Theme.DAY) return 1;
        if (t == Theme.EMBER) return 0;
        if (t == Theme.RELIC) return 2;
        if (t == Theme.BRONZE) return 3;
        if (t == Theme.ECLIPSE) return 4;
        return 1;
    }

    /** The track whose stream should be playing (-1: none yet). */
    public int playing = -1;
    /** Bumped every time {@link #playing} must start again from its top: the game restarts its stream when this moves. */
    public int starts;
    private int place = -1, next = -1;
    private float fade, duck = 1f;

    /** The game is now somewhere that opens with track t. */
    public void want(int t) {
        if (t == place) return;
        place = t;
        next = t == playing ? -1 : t;   // back to the track still fading out: it fades back in
    }

    /** The playing track reached its end. */
    public void ended() {
        if (playing < 0 || next >= 0) return;
        playing = (playing + 1) % TRACKS.length;
        starts++;
    }

    public void update(float dt, boolean paused) {
        if (next >= 0 && (playing < 0 || fade <= 0f)) {
            playing = next;
            next = -1;
            fade = 0f;
            starts++;
        }
        fade = next >= 0 ? Math.max(0f, fade - dt / FADE_OUT) : Math.min(1f, fade + dt / FADE_IN);
        float target = paused ? Mix.fromDb(PAUSE_DB) : 1f;
        float step = dt / DUCK_TIME;
        duck += Math.max(-step, Math.min(step, target - duck));
    }

    /** Linear gain on the playing track, before the sliders and {@code musicDb}. */
    public float gain() { return playing < 0 ? 0f : fade * duck; }
}
