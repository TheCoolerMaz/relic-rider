package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;

/**
 * The main menu's items, selection and layout, in screen pixels with y up. Plain maths, no Gdx.*
 * calls: the game feeds it keys and the pointer and draws what it lays out.
 */
public final class MainMenu {
    public enum Item { RESUME, CAMPAIGN, FREE, RACE, DOGFIGHT, PURSUIT, SENSITIVITY, SHAKE, LOOK, QUIT, BACK, LEVEL }

    /**
     * Mouse sensitivity, a multiplier on all mouse motion in even steps of 2^(1/4) (19% each), so
     * every press of Left/Right feels the same size: step 0 is 1x (the tuned feel), MIN_STEP 0.125x
     * for a fast, high-DPI mouse, MAX_STEP 2.8x for a slow one.
     */
    public static final int MIN_STEP = -12, MAX_STEP = 6;
    public int sensStep;

    /**
     * Screen shake, the player's motion setting (game-feel / accessibility): 0 to 100% in quarter
     * steps, multiplying every shake. 0 turns shake off; the game still reads without it.
     */
    public static final int SHAKE_STEPS = 4;
    public int shakeStep = SHAKE_STEPS;

    /** The shake multiplier, 0..1. */
    public float shake() { return shakeStep / (float) SHAKE_STEPS; }

    /** Set the shake step, clamped; true if it changed. */
    public boolean setShakeStep(int step) {
        int s = MathUtils.clamp(step, 0, SHAKE_STEPS);
        if (s == shakeStep) return false;
        shakeStep = s;
        return true;
    }

    /** The visual type, an index into {@link Theme#ALL}: the player's own, like the sliders. */
    public int look;

    /** Step the look by d, wrapping; true if it changed. */
    public boolean cycleLook(int d) {
        int n = Theme.ALL.length, l = ((look + d) % n + n) % n;
        if (l == look) return false;
        look = l;
        return true;
    }

    /** True for rows that pick one of a few values (Left/Right, Enter or a click steps through them). */
    public static boolean isChoice(Item item) { return item == Item.LOOK; }

    /** True for the rows that are sliders. */
    public static boolean isSlider(Item item) { return item == Item.SENSITIVITY || item == Item.SHAKE; }

    /** A slider row's lowest and highest step. */
    public static int minStep(Item item) { return item == Item.SHAKE ? 0 : MIN_STEP; }

    public static int maxStep(Item item) { return item == Item.SHAKE ? SHAKE_STEPS : MAX_STEP; }

    /** A slider row's step now. */
    public int stepOf(Item item) { return item == Item.SHAKE ? shakeStep : sensStep; }

    /** A slider row's value as the menu shows it. */
    public String valueLabel(Item item) {
        if (item == Item.LOOK) return Theme.ALL[look].label;
        return item == Item.SHAKE ? Math.round(shake() * 100f) + "%" : label(sensStep);
    }

    public final Array<Item> items = new Array<>();
    /** Per row: the index into Level.ALL of a LEVEL row, else -1. */
    public final IntArray levelOf = new IntArray();
    public int selected;
    /** The mode being flown, shown on its row; null before the first pick. */
    public GameMode playing;
    /** The level being flown (index into Level.ALL), or -1. */
    public int playingLevel = -1;
    /** True while the menu shows the campaign's level list rather than the main page. */
    public boolean levelsPage;
    /** How many levels are open to play (the first always; each completed one opens the next). */
    public int unlocked = 1;
    /** Levels completed (index into Level.ALL). */
    public boolean[] done = new boolean[Level.ALL.length];

    // Layout from the last layout() call.
    public float scale, panelX, panelY, panelW, panelH, rowH, headerH, footerH;

    /**
     * Open on `current`: Resume first when a flight is in progress (and selected), otherwise the
     * current mode is selected so Enter flies it. Quit only where the game can close itself.
     */
    public void open(boolean inGame, GameMode current, boolean canQuit) { open(inGame, current, -1, canQuit); }

    /**
     * The main page. At boot the Campaign is selected (the way in for a new player); in flight,
     * Resume. `level` is the level being flown, or -1.
     */
    public void open(boolean inGame, GameMode current, int level, boolean canQuit) {
        levelsPage = false;
        items.clear();
        levelOf.clear();
        if (inGame) items.add(Item.RESUME);
        items.addAll(Item.CAMPAIGN, Item.FREE, Item.RACE, Item.DOGFIGHT, Item.PURSUIT, Item.SENSITIVITY, Item.SHAKE, Item.LOOK);
        if (canQuit) items.add(Item.QUIT);
        for (int i = 0; i < items.size; i++) levelOf.add(-1);
        playing = inGame && level < 0 ? current : null;   // a level shows on the Campaign row, not its mode's
        playingLevel = inGame ? level : -1;
        selected = inGame ? 0 : items.indexOf(Item.CAMPAIGN, true);
    }

    /** The campaign's page: Back, then one row per level; the next level to play is selected. */
    public void openLevels() {
        levelsPage = true;
        items.clear();
        levelOf.clear();
        items.add(Item.BACK);
        levelOf.add(-1);
        for (int i = 0; i < Level.ALL.length; i++) { items.add(Item.LEVEL); levelOf.add(i); }
        int next = 0;   // the first open level not yet done, else the level flown, else the last open one
        while (next < Math.min(unlocked, Level.ALL.length) - 1 && done[next]) next++;
        if (playingLevel >= 0 && done[next]) next = playingLevel;
        selected = 1 + next;
    }

    /** True if level i (index into Level.ALL) can be flown. */
    public boolean isUnlocked(int i) { return i >= 0 && i < Math.max(1, unlocked); }

    /** The level on row i, or -1. */
    public int levelAt(int row) { return row >= 0 && row < levelOf.size ? levelOf.get(row) : -1; }

    /** The row for a level's number key on the campaign page (1-9), or -1. */
    public int indexOfLevel(int number) {
        return levelsPage && number >= 1 && number <= Level.ALL.length ? number : -1;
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
        if (levelsPage || number < 1 || number > GameMode.values().length) return -1;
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
        rowH = (levelsPage ? 52f : 62f) * scale;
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

    /** Where a sensitivity step sits on the track. */
    public float stepX(int step) { return stepX(Item.SENSITIVITY, step); }

    /** The sensitivity step nearest x on the track (beyond its ends: the end). */
    public int stepAt(float x) { return stepAt(Item.SENSITIVITY, x); }

    /** Where a step of a slider row sits on the track. */
    public float stepX(Item item, int step) {
        int lo = minStep(item), hi = maxStep(item);
        return trackX0 + (trackX1 - trackX0) * (step - lo) / (float) (hi - lo);
    }

    /** The step of a slider row nearest x on the track (beyond its ends: the end). */
    public int stepAt(Item item, float x) {
        int lo = minStep(item), hi = maxStep(item);
        float f = MathUtils.clamp((x - trackX0) / (trackX1 - trackX0), 0f, 1f);
        return lo + Math.round(f * (hi - lo));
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
