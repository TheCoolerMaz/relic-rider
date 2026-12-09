package relicrider;

import static org.junit.Assert.*;

import org.junit.Test;

public class MainMenuTest {
    @Test public void atBootTheCampaignIsSelectedAndThereIsNoResume() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.DOGFIGHT, true);
        assertFalse(m.items.contains(MainMenu.Item.RESUME, true));
        assertEquals("a new player starts the campaign", MainMenu.Item.CAMPAIGN, m.current());
        assertNull(m.playing);
    }

    @Test public void inGameResumeComesFirstAndIsSelected() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.RACE, false);
        assertEquals(MainMenu.Item.RESUME, m.current());
        assertEquals(GameMode.RACE, m.playing);
        assertFalse("no Quit in the browser", m.items.contains(MainMenu.Item.QUIT, true));
    }

    /** The web build grabs the pointer on a click only where that click starts a flight: settings rows keep the cursor. */
    @Test public void onlyRowsThatFlyGrabTheMouse() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.RACE, true);
        for (int i = 0; i < m.items.size; i++) {
            MainMenu.Item it = m.items.get(i);
            assertEquals(it.toString(), it == MainMenu.Item.RESUME || it == MainMenu.Item.RACE, m.startsFlight(i));
        }
        assertFalse("no row under the cursor", m.startsFlight(-1));
        m.unlocked = 2;
        m.openLevels();
        int open = 0, locked = 0;
        for (int i = 0; i < m.items.size; i++) {
            int lv = m.levelAt(i);
            if (lv < 0) assertFalse(m.items.get(i).toString(), m.startsFlight(i));
            else if (m.isUnlocked(lv)) { assertTrue(m.startsFlight(i)); open++; }
            else { assertFalse("a locked level doesn't fly", m.startsFlight(i)); locked++; }
        }
        assertEquals(2, open);
        assertEquals(Level.ALL.length - 2, locked);
    }

    @Test public void selectionWrapsBothWays() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.FREE, false);   // campaign, free flight, sensitivity, volume, music, effects
        m.move(-1);
        assertEquals(MainMenu.Item.EFFECTS, m.current());
        m.move(1);
        assertEquals(MainMenu.Item.CAMPAIGN, m.current());
        m.move(7);
        assertEquals(MainMenu.Item.RACE, m.current());
    }

    /** Designer, 2026-12-07: the campaign and one mode, the race renamed Free flight; no screen shake row. */
    @Test public void theMainPageIsTheCampaignFreeFlightAndTheSettings() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.RACE, true);
        assertEquals("RESUME, CAMPAIGN, RACE, SENSITIVITY, VOLUME, MUSIC, EFFECTS, QUIT", m.items.toString(", "));
        assertEquals("Free flight", GameMode.RACE.label);
        assertEquals("shake runs at half strength", 0.5f, MainMenu.SHAKE, 0f);
        assertEquals("number keys pick levels only", -1, m.indexOfLevel(1));
    }

    /**
     * Designer, 2026-12-08: "add a menu for the ik-test": a row after Free flight opens a page of the surfer's clips,
     * the stance picked first; without the surfer's file there is no row.
     */
    @Test public void theIkTestPageListsTheSurfersClips() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.RACE, true);
        assertFalse("hidden from players (itch release, 2026-12-09)", m.items.contains(MainMenu.Item.IK_TEST, true));
        m.ikTest = true;   // -PikTest=true
        m.open(false, GameMode.RACE, true);
        assertEquals(MainMenu.Item.IK_TEST, m.items.get(2));
        m.openIkTest(Surfer.CLIPS.length);
        assertTrue(m.ikPage);
        assertEquals(MainMenu.Item.BACK, m.items.get(0));
        assertEquals("back, the clips, all of them in turn, the 360 view, fly close", 1 + Surfer.CLIPS.length + 3, m.items.size);
        assertEquals(Surfer.STANCE, m.clipAt(m.selected));
        assertEquals(Surfer.FLIP, m.clipAt(1 + Surfer.FLIP));
        assertTrue("the row after the clips plays them all", m.isSequence(m.clipAt(1 + Surfer.CLIPS.length)));
        assertFalse(m.isSequence(Surfer.FLIP));
        assertEquals(MainMenu.Item.ORBIT, m.items.get(m.items.size - 2));
        // designer, 2026-12-09: fly with mouse and keys while the view stays close on her, its angle changeable
        assertEquals(MainMenu.Item.IK_FLY, m.items.peek());
        assertTrue("its click grabs the pointer on the web", m.startsFlight(m.items.size - 1));
        assertTrue(MainMenu.isChoice(MainMenu.Item.ORBIT));
        assertEquals("Off", m.valueLabel(MainMenu.Item.ORBIT));
        m.orbit = true;
        assertEquals("On", m.valueLabel(MainMenu.Item.ORBIT));
        assertEquals("clip rows are not levels", -1, m.levelAt(1));
        m.layout(1280, 720);
        assertTrue("the panel sits left of the surfer", m.panelX + m.panelW < 1280 * 0.6f);
        m.open(true, GameMode.RACE, true);
        assertFalse(m.ikPage);
        assertEquals(-1, m.clipAt(1));
        m.ikTest = false;
        m.open(false, GameMode.RACE, true);
        assertFalse(m.items.contains(MainMenu.Item.IK_TEST, true));
    }

    /**
     * Designer, 2026-12-07: "the look shouldn't be available in the main menu, only in the free flight"; 2026-12-09:
     * "the 'look' cycle applied to the free flight menu option": no Look row, the Free flight row carries it, on every page.
     */
    @Test public void theFreeFlightRowCarriesTheLook() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.RACE, true);
        assertEquals("boot: CAMPAIGN, RACE, SENSITIVITY, VOLUME, MUSIC, EFFECTS, QUIT", "boot: " + m.items.toString(", "));
        assertTrue(MainMenu.carriesLook(MainMenu.Item.RACE));
        assertFalse(MainMenu.carriesLook(MainMenu.Item.CAMPAIGN));
        assertEquals("Day", m.valueLabel(MainMenu.Item.RACE));
        m.layout(1280, 720);
        int row = m.items.indexOf(MainMenu.Item.RACE, true);
        float right = m.panelX + m.panelW - 30f;
        assertTrue("a click on its value steps the look", m.onLookValue(row, right));
        assertFalse("... and doesn't grab the pointer on the web", m.startsFlight(row, right));
        assertFalse(m.onLookValue(row, m.panelX + 30f));
        assertTrue("a click on its name flies", m.startsFlight(row, m.panelX + 30f));
        assertFalse("no other row has the value", m.onLookValue(m.items.indexOf(MainMenu.Item.CAMPAIGN, true), right));
        m.open(true, GameMode.RACE, 2, true);
        assertTrue("a level's pause menu still offers Free flight's look", m.items.contains(MainMenu.Item.RACE, true));
    }

    /** The boot menu leaves the right of the screen to the demo flight; over a paused flight it is centred. */
    @Test public void theBootMenuSitsLeftOfTheDemo() {
        MainMenu m = new MainMenu();
        for (int[] size : new int[][] {{1280, 720}, {1920, 1080}, {3440, 1440}, {800, 400}}) {
            m.open(false, GameMode.RACE, true);
            m.layout(size[0], size[1]);
            assertTrue("on screen at " + size[0], m.panelX >= 16f && m.panelX + m.panelW <= size[0] - 16f);
            if (size[0] >= 1280) assertTrue("leaves the right side free at " + size[0], m.panelX + m.panelW < size[0] * 0.6f);
            m.openLevels();
            m.layout(size[0], size[1]);
            assertTrue("the campaign page too", m.title && m.panelX + m.panelW / 2f < size[0] / 2f);
            m.open(true, GameMode.RACE, true);
            m.layout(size[0], size[1]);
            assertEquals("centred in flight", size[0] / 2f, m.panelX + m.panelW / 2f, 0.5f);
        }
    }

    @Test public void clicksLandOnTheRowUnderThemAndMissOutsideThePanel() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);   // resume, campaign, free flight, sensitivity, look, volume, music, effects, quit
        for (int[] size : new int[][] {{1280, 720}, {1920, 1080}, {3440, 1440}, {1280, 800}, {800, 400}}) {
            m.layout(size[0], size[1]);
            assertTrue("fits " + size[0] + "x" + size[1], m.panelY >= 15f && m.panelX >= 15f);
            float cx = m.panelX + m.panelW / 2;
            for (int i = 0; i < m.items.size; i++)
                assertEquals(i, m.itemAt(cx, m.rowY(i) + m.rowH / 2));
            assertEquals("header", -1, m.itemAt(cx, m.panelY + m.panelH - m.headerH / 2));
            assertEquals("left of the panel", -1, m.itemAt(m.panelX - 5, m.rowY(0) + 1));
        }
    }

    @Test public void modesRoundTripThroughTheTunables() {
        Tunables t = new Tunables();
        for (GameMode g : GameMode.values()) {
            g.apply(t);
            assertEquals(g, GameMode.of(t));
        }
        assertEquals(GameMode.RACE, MainMenu.modeOf(MainMenu.Item.RACE));
        t.race = true;
        t.dogfight = true;
        t.pursuit = false;
        assertEquals("dogfight wins when both are on", GameMode.DOGFIGHT, GameMode.of(t));
        t.pursuit = true;
        assertEquals("pursuit is a kind of dogfight", GameMode.PURSUIT, GameMode.of(t));
        assertNull(MainMenu.modeOf(MainMenu.Item.RESUME));
    }

    @Test public void sensitivityStepsAreEvenAndClamped() {
        MainMenu m = new MainMenu();
        assertEquals("starts at the tuned feel", 1f, m.sensitivity(), 1e-6f);
        assertEquals("100%", MainMenu.label(0));
        assertEquals("each step is the same ratio", MainMenu.sensitivityOf(1) / MainMenu.sensitivityOf(0),
                MainMenu.sensitivityOf(-5) / MainMenu.sensitivityOf(-6), 1e-5f);
        assertEquals("four steps halve it", 0.5f, MainMenu.sensitivityOf(-4), 1e-6f);
        assertEquals("13%", MainMenu.label(MainMenu.MIN_STEP));
        assertEquals("283%", MainMenu.label(MainMenu.MAX_STEP));
        assertTrue(m.adjust(-1));
        assertEquals(-1, m.sensStep);
        assertTrue(m.setStep(-100));
        assertEquals(MainMenu.MIN_STEP, m.sensStep);
        assertFalse("already at the end", m.adjust(-1));
        m.setStep(100);
        assertEquals(MainMenu.MAX_STEP, m.sensStep);
    }

    @Test public void theSliderTrackMapsClicksToSteps() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);
        for (int[] size : new int[][] {{1280, 720}, {3440, 1440}, {800, 400}}) {
            m.layout(size[0], size[1]);
            assertTrue("the track sits inside the panel", m.trackX0 > m.panelX + m.panelW / 2 - 1 && m.trackX1 < m.panelX + m.panelW);
            for (MainMenu.Item item : new MainMenu.Item[] {MainMenu.Item.SENSITIVITY, MainMenu.Item.VOLUME, MainMenu.Item.MUSIC, MainMenu.Item.EFFECTS}) {
                for (int step = MainMenu.minStep(item); step <= MainMenu.maxStep(item); step++)
                    assertEquals(step, m.stepAt(item, m.stepX(item, step)));
                assertEquals("past the left end", MainMenu.minStep(item), m.stepAt(item, m.trackX0 - 50));
                assertEquals("past the right end", MainMenu.maxStep(item), m.stepAt(item, m.trackX1 + 50));
            }
            assertTrue(m.onTrack(m.stepX(MainMenu.Item.SENSITIVITY, 0)));
            assertFalse("the label side of the row is not the slider", m.onTrack(m.panelX + 30));
        }
    }

    @Test public void lookCyclesThroughEveryThemeAndWraps() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);
        assertFalse(MainMenu.isSlider(MainMenu.Item.RACE));
        assertEquals("Day", m.valueLabel(MainMenu.Item.RACE));
        for (int i = 1; i <= Theme.ALL.length; i++) {
            assertTrue(m.cycleLook(1));
            assertEquals(Theme.ALL[i % Theme.ALL.length].label, m.valueLabel(MainMenu.Item.RACE));
        }
        assertTrue(m.cycleLook(-1));
        assertEquals(Theme.ALL[Theme.ALL.length - 1].label, m.valueLabel(MainMenu.Item.RACE));
    }

    @Test public void volumeSlidersRunOffToFullInTenEvenSteps() {
        MainMenu m = new MainMenu();
        for (MainMenu.Item item : new MainMenu.Item[] {MainMenu.Item.VOLUME, MainMenu.Item.MUSIC, MainMenu.Item.EFFECTS}) {
            assertTrue(MainMenu.isSlider(item));
            assertEquals("starts full", "100%", m.sliderLabel(item));
            assertFalse("already full", m.setStep(item, 11));
            assertTrue(m.setStep(item, -3));
            assertEquals("Off", m.sliderLabel(item));
            assertTrue(m.setStep(item, 5));
            assertEquals("50%", m.sliderLabel(item));
        }
        assertEquals("the sensitivity is untouched", 0, m.sensStep);
        assertEquals("master x effects", Mix.gain(5) * Mix.gain(5), m.mix.effectsGain(), 1e-7f);
    }
}
