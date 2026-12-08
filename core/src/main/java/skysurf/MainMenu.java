package skysurf;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Array;

/**
 * The main menu's items, selection and layout, in screen pixels with y up. Plain maths, no Gdx.*
 * calls: the game feeds it keys and the pointer and draws what it lays out.
 */
public final class MainMenu {
    public enum Item { RESUME, FREE, RACE, DOGFIGHT, PURSUIT, SENSITIVITY, QUIT }

    /**
     * Mouse sensitivity, a multiplier on all mouse motion in even steps of 2^(1/4) (19% each), so
     * every press of Left/Right feels the same size: step 0 is 1x (the tuned feel), MIN_STEP 0.125x
     * for a fast, high-DPI mouse, MAX_STEP 2.8x for a slow one.
     */
    public static final int MIN_STEP = -12, MAX_STEP = 6;
    public int sensStep;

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
        items.addAll(Item.FREE, Item.RACE, Item.DOGFIGHT, Item.PURSUIT, Item.SENSITIVITY);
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

    /** The multiplier for a sensitivity step. */
    public static float sensitivityOf(int step) { return (float) Math.pow(2.0, step / 4.0); }

    public float sensitivity() { return sensitivityOf(sensStep); }

    /** Change the sensitivity by d steps, clamped; true if it changed. */
    public boolean adjust(int d) { return setStep(sensStep + d); }

    /** Set the sensitivity step, clamped; true if it changed. */
    public boolean setStep(int step) {
        int s = MathUtils.clamp(step, MIN_STEP, MAX_STEP);
        if (s == sensStep) return false;
        sensStep = s;
        return true;
    }

    /** The sensitivity as the menu shows it, e.g. "100%". */
    public static String label(int step) { return Math.round(sensitivityOf(step) * 100f) + "%"; }

    /** The row for a mode's number key (1 free flight, 2 race, 3 dogfight, 4 pursuers), or -1. */
    public int indexOfMode(int number) {
        if (number < 1 || number > GameMode.values().length) return -1;
        return items.indexOf(itemOf(GameMode.values()[number - 1]), true);
    }

    public static Item itemOf(GameMode m) {
        switch (m) {
            case RACE: return Item.RACE;
            case DOGFIGHT: return Item.DOGFIGHT;
            case PURSUIT: return Item.PURSUIT;
            default: return Item.FREE;
        }
    }

    /** The mode an item starts, or null (Resume, Quit). */
    public static GameMode modeOf(Item item) {
        switch (item) {
            case FREE: return GameMode.FREE;
            case RACE: return GameMode.RACE;
            case DOGFIGHT: return GameMode.DOGFIGHT;
            case PURSUIT: return GameMode.PURSUIT;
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
        float pad = 24f * scale;
        trackX0 = panelX + panelW * 0.52f;
        trackX1 = panelX + panelW - pad - 64f * scale;   // room for "283%" to its right
    }

    // The sensitivity slider's track, from the last layout() call (x in pixels; y is its row's middle).
    public float trackX0, trackX1;

    /** Where a step sits on the track. */
    public float stepX(int step) {
        return trackX0 + (trackX1 - trackX0) * (step - MIN_STEP) / (float) (MAX_STEP - MIN_STEP);
    }

    /** The step nearest x on the track (beyond its ends: the end). */
    public int stepAt(float x) {
        float f = MathUtils.clamp((x - trackX0) / (trackX1 - trackX0), 0f, 1f);
        return MIN_STEP + Math.round(f * (MAX_STEP - MIN_STEP));
    }

    /** True if x is on the slider's part of a row (the track plus a margin), so a click sets it. */
    public boolean onTrack(float x) { return x >= trackX0 - 16f * scale && x <= trackX1 + 16f * scale; }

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
