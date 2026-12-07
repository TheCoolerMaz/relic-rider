package skysurf;

import static org.junit.Assert.*;

import org.junit.Test;

public class MainMenuTest {
    @Test public void atBootTheFilesModeIsSelectedAndThereIsNoResume() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.DOGFIGHT, true);
        assertFalse(m.items.contains(MainMenu.Item.RESUME, true));
        assertEquals(MainMenu.Item.DOGFIGHT, m.current());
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
        m.open(false, GameMode.FREE, false);   // free, race, dogfight
        m.move(-1);
        assertEquals(MainMenu.Item.DOGFIGHT, m.current());
        m.move(1);
        assertEquals(MainMenu.Item.FREE, m.current());
        m.move(4);
        assertEquals(MainMenu.Item.RACE, m.current());
    }

    @Test public void numberKeysFindTheModesRowWithOrWithoutResume() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);
        assertEquals(MainMenu.Item.DOGFIGHT, m.items.get(m.indexOfMode(3)));
        assertEquals(MainMenu.Item.FREE, m.items.get(m.indexOfMode(1)));
        assertEquals(-1, m.indexOfMode(4));
    }

    @Test public void clicksLandOnTheRowUnderThemAndMissOutsideThePanel() {
        MainMenu m = new MainMenu();
        m.open(true, GameMode.FREE, true);   // resume, free, race, dogfight, quit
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
        assertEquals("dogfight wins when both are on", GameMode.DOGFIGHT, GameMode.of(t));
        assertNull(MainMenu.modeOf(MainMenu.Item.RESUME));
    }
}
