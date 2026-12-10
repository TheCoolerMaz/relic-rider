package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.utils.Disposable;

/** The soundtrack's stream: Soundtrack picks the track and its fades, this plays it through one libGDX Music. */
final class MusicPlayer implements Disposable {
    private final Soundtrack soundtrack = new Soundtrack();
    /** How a track's file gets readable (the web fetches it in the background). */
    private final Soundtrack.Fetch fetch;
    /** Off in captures, and for good once a track fails to open. */
    boolean on;
    private Music music;
    private int starts;
    private final boolean[] fetched = new boolean[Soundtrack.TRACKS.length];
    private final boolean[] fetching = new boolean[Soundtrack.TRACKS.length];

    MusicPlayer(Soundtrack.Fetch fetch) { this.fetch = fetch; }

    /**
     * The soundtrack follows where the game is: `want` is the boot menu's track behind the demo, the look's
     * track in a flight, dipped while it is paused behind the menu. A new start (Soundtrack.starts)
     * drops the old stream at once (it has already faded out) and opens the new track from its top
     * once its file is readable. `gain` is the player's music volume times the mix's level.
     */
    void update(float delta, int want, boolean paused, float gain) {
        if (!on) return;
        soundtrack.want(want);
        soundtrack.update(delta, paused);
        if (starts != soundtrack.starts) {
            if (music != null) { music.dispose(); music = null; }
            int t = soundtrack.playing;
            if (!fetchTrack(t)) return;
            try {
                music = Gdx.audio.newMusic(Gdx.files.internal(Soundtrack.TRACKS[t]));
                music.setOnCompletionListener(m -> soundtrack.ended());
                music.setVolume(0f);
                music.play();
                Gdx.app.log("RelicRider", "music: " + Soundtrack.TRACKS[t]);
            } catch (Throwable e) {
                Gdx.app.error("RelicRider", "no music: " + e);
                on = false;
                return;
            }
            starts = soundtrack.starts;
            fetchTrack((t + 1) % Soundtrack.TRACKS.length);   // the web has the next one ready when this ends
        }
        if (music != null) music.setVolume(gain * soundtrack.gain());
    }

    /** True once track t's file is readable; the first call starts fetching it. */
    private boolean fetchTrack(int t) {
        if (!fetching[t]) {
            fetching[t] = true;
            fetch.fetch(Soundtrack.TRACKS[t], () -> fetched[t] = true);
        }
        return fetched[t];
    }

    @Override public void dispose() {
        if (music != null) music.dispose();
    }
}
