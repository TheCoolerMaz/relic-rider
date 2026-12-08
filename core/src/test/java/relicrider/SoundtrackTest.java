package relicrider;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/** Which track plays where, the fades between them and the pause dip (Soundtrack). */
public class SoundtrackTest {
    private static final float DT = 1f / 60f;

    private static void run(Soundtrack s, float secs, boolean paused) {
        for (int i = 0; i < Math.round(secs / DT); i++) s.update(DT, paused);
    }

    @Test public void everyTrackIsAnOggInTheAssetsAndEveryOneIsHeard() throws Exception {
        Path root = SourceScan.projectRoot();
        Set<Integer> used = new HashSet<>();
        used.add(Soundtrack.MENU);
        for (Theme t : Theme.ALL) used.add(Soundtrack.forLook(t));
        assertEquals("every track opens some place", Soundtrack.TRACKS.length, used.size());
        for (String path : Soundtrack.TRACKS) {
            Path f = root.resolve("assets").resolve(path);
            assertTrue(path + " exists", Files.isRegularFile(f));
            byte[] head = new byte[4];
            System.arraycopy(Files.readAllBytes(f), 0, head, 0, 4);
            assertEquals(path + " is an Ogg stream", "OggS", new String(head, "US-ASCII"));
        }
    }

    @Test public void theMenuStartsItsTrackAtOnceAndFadesIn() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.MENU);
        s.update(DT, false);
        assertEquals(Soundtrack.MENU, s.playing);
        assertEquals(1, s.starts);
        run(s, Soundtrack.FADE_IN, false);
        assertEquals(1f, s.gain(), 1e-4f);
    }

    @Test public void aNewLookFadesTheOldTrackOutThenStartsItsOwnFromTheTop() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.MENU);
        run(s, 2f, false);
        s.want(Soundtrack.forLook(Theme.RELIC));
        run(s, Soundtrack.FADE_OUT / 2f, false);
        assertEquals("still the menu's track, half faded", Soundtrack.MENU, s.playing);
        assertEquals(0.5f, s.gain(), 0.05f);
        run(s, Soundtrack.FADE_OUT / 2f + 2 * DT, false);
        assertEquals(Soundtrack.forLook(Theme.RELIC), s.playing);
        assertEquals("started from its top", 2, s.starts);
        run(s, Soundtrack.FADE_IN, false);
        assertEquals(1f, s.gain(), 1e-4f);
    }

    @Test public void theSameTrackKeepsPlayingAcrossARestartOrAnEmberLevelFromTheMenu() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.MENU);
        run(s, 1f, false);
        s.want(Soundtrack.forLook(Theme.EMBER));   // Ember opens with the menu's track
        s.want(Soundtrack.forLook(Theme.EMBER));   // the level restarted
        run(s, 3f, false);
        assertEquals(1, s.starts);
        assertEquals(1f, s.gain(), 1e-4f);
    }

    @Test public void turningBackMidFadeFadesTheSameTrackBackIn() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.forLook(Theme.DAY));
        run(s, 1f, false);
        s.want(Soundtrack.forLook(Theme.BRONZE));
        run(s, 0.5f, false);
        s.want(Soundtrack.forLook(Theme.DAY));
        run(s, 1f, false);
        assertEquals(Soundtrack.forLook(Theme.DAY), s.playing);
        assertEquals("never restarted", 1, s.starts);
        assertEquals(1f, s.gain(), 1e-4f);
    }

    @Test public void anEndedTrackMovesOnToTheNextAndWraps() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.TRACKS.length - 1);
        run(s, 1f, false);
        s.ended();
        assertEquals(0, s.playing);
        assertEquals(2, s.starts);
        run(s, DT, false);
        assertEquals("no fade on a track change at the end", 1f, s.gain(), 1e-4f);
    }

    @Test public void pausingDipsTheMusicAndResumingBringsItBack() {
        Soundtrack s = new Soundtrack();
        s.want(Soundtrack.MENU);
        run(s, 1f, false);
        run(s, 1f, true);
        assertEquals(Mix.fromDb(Soundtrack.PAUSE_DB), s.gain(), 1e-4f);
        run(s, Soundtrack.DUCK_TIME + DT, false);
        assertEquals(1f, s.gain(), 1e-4f);
    }
}
