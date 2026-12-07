package skysurf;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Array;

/**
 * The main menu's items, selection and layout, in screen pixels with y up. Plain maths, no Gdx.*
 * calls: the game feeds it keys and the pointer and draws what it lays out.
 */
public final class MainMenu {
    public enum Item { RESUME, FREE, RACE, DOGFIGHT, QUIT }

    public final Array<Item> items = new Array<>();
    public int selected;
    /** The mode being flown, shown on its row; null before the first pick. */
    public GameMode playing;

    // Layout from the last layout() call.
    public float scale, panelX, panelY, panelW, panelH, rowH, headerH, footerH;

    /**
     * Open on `current`: Resume first when a flight is in progress (and selected), otherwise the
     * current mode is selected so Enter flies it. Quit only where the game can close itself.
     */
    public void open(boolean inGame, GameMode current, boolean canQuit) {
        items.clear();
        if (inGame) items.add(Item.RESUME);
        items.addAll(Item.FREE, Item.RACE, Item.DOGFIGHT);
        if (canQuit) items.add(Item.QUIT);
        playing = inGame ? current : null;
        selected = inGame ? 0 : Math.max(0, items.indexOf(itemOf(current), true));
    }

    /** Move the selection by d rows, wrapping. */
    public void move(int d) {
        if (items.size == 0) return;
        selected = ((selected + d) % items.size + items.size) % items.size;
    }

    public Item current() { return items.get(selected); }

    /** The row for a mode's number key (1 free flight, 2 race, 3 dogfight), or -1. */
    public int indexOfMode(int number) {
        if (number < 1 || number > GameMode.values().length) return -1;
        return items.indexOf(itemOf(GameMode.values()[number - 1]), true);
    }

    public static Item itemOf(GameMode m) {
        return m == GameMode.RACE ? Item.RACE : m == GameMode.DOGFIGHT ? Item.DOGFIGHT : Item.FREE;
    }

    /** The mode an item starts, or null (Resume, Quit). */
    public static GameMode modeOf(Item item) {
        switch (item) {
            case FREE: return GameMode.FREE;
            case RACE: return GameMode.RACE;
            case DOGFIGHT: return GameMode.DOGFIGHT;
            default: return null;
        }
    }

    /**
     * A centred panel sized for a 1280x720 window and scaled with the height (1x to 2.5x), so it
     * keeps its proportions from 720p to 4K and never runs off a short window.
     */
    public void layout(int w, int h) {
        scale = MathUtils.clamp(h / 720f, 1f, 2.5f);
        panelW = Math.min(560f * scale, w - 32f);
        rowH = 62f * scale;
        headerH = 104f * scale;
        footerH = 54f * scale;
        panelH = headerH + items.size * rowH + footerH;
        if (panelH > h - 32f) {   // a very short window: shrink everything to fit
            float k = (h - 32f) / panelH;
            scale *= k; rowH *= k; headerH *= k; footerH *= k; panelH = h - 32f;
        }
        panelX = (w - panelW) / 2f;
        panelY = (h - panelH) / 2f;
    }

    /** Bottom edge of row i (rows run top to bottom under the header). */
    public float rowY(int i) { return panelY + panelH - headerH - (i + 1) * rowH; }

    /** The row under a point (y up), or -1. */
    public int itemAt(float x, float y) {
        if (x < panelX || x > panelX + panelW) return -1;
        for (int i = 0; i < items.size; i++) {
            float y0 = rowY(i);
            if (y >= y0 && y < y0 + rowH) return i;
        }
        return -1;
    }
}
