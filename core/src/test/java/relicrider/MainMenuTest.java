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

    @Test public void selectionWrapsBothWays() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.FREE, false);   // campaign, free, race, dogfight, pursuit, sensitivity, shake, look
        m.move(-1);
        assertEquals(MainMenu.Item.LOOK, m.current());
        m.move(1);
        assertEquals(MainMenu.Item.CAMPAIGN, m.current());
        m.move(10);
        assertEquals(MainMenu.Item.RACE, m.current());
    }

    @Test public void numberKeysFindTheModesRowWithOrWithoutResume() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);
        assertEquals(MainMenu.Item.DOGFIGHT, m.items.get(m.indexOfMode(3)));
        assertEquals(MainMenu.Item.FREE, m.items.get(m.indexOfMode(1)));
        assertEquals(MainMenu.Item.PURSUIT, m.items.get(m.indexOfMode(4)));
        assertEquals(-1, m.indexOfMode(5));
    }

    @Test public void clicksLandOnTheRowUnderThemAndMissOutsideThePanel() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);   // resume, free, race, dogfight, pursuit, sensitivity, shake, quit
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
            assertEquals(g, MainMenu.modeOf(MainMenu.itemOf(g)));
        }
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
            for (int step = MainMenu.MIN_STEP; step <= MainMenu.MAX_STEP; step++)
                assertEquals(step, m.stepAt(m.stepX(step)));
            assertEquals("past the left end", MainMenu.MIN_STEP, m.stepAt(m.trackX0 - 50));
            assertEquals("past the right end", MainMenu.MAX_STEP, m.stepAt(m.trackX1 + 50));
            assertTrue(m.onTrack(m.stepX(0)));
            assertFalse("the label side of the row is not the slider", m.onTrack(m.panelX + 30));
        }
    }

    @Test public void screenShakeIsASliderFromOffToFull() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.FREE, true);
        assertTrue(m.items.contains(MainMenu.Item.SHAKE, true));
        assertEquals("full by default", 1f, m.shake(), 0f);
        assertFalse(m.setShakeStep(9));
        assertTrue(m.setShakeStep(-3));
        assertEquals("off", 0f, m.shake(), 0f);
        assertEquals("0%", m.valueLabel(MainMenu.Item.SHAKE));
        m.layout(1280, 720);
        for (int step = 0; step <= MainMenu.SHAKE_STEPS; step++)
            assertEquals(step, m.stepAt(MainMenu.Item.SHAKE, m.stepX(MainMenu.Item.SHAKE, step)));
        assertEquals(MainMenu.SHAKE_STEPS, m.stepAt(MainMenu.Item.SHAKE, m.trackX1 + 40));
    }

    @Test public void lookCyclesThroughEveryThemeAndWraps() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.FREE, true);
        assertTrue(m.items.contains(MainMenu.Item.LOOK, true));
        assertTrue(MainMenu.isChoice(MainMenu.Item.LOOK));
        assertFalse(MainMenu.isSlider(MainMenu.Item.LOOK));
        assertEquals("Day", m.valueLabel(MainMenu.Item.LOOK));
        for (int i = 1; i <= Theme.ALL.length; i++) {
            assertTrue(m.cycleLook(1));
            assertEquals(Theme.ALL[i % Theme.ALL.length].label, m.valueLabel(MainMenu.Item.LOOK));
        }
        assertTrue(m.cycleLook(-1));
        assertEquals(Theme.ALL[Theme.ALL.length - 1].label, m.valueLabel(MainMenu.Item.LOOK));
    }
}
