package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;

/**
 * The main menu's items, selection and layout, in screen pixels with y up. Plain maths, no Gdx.*
 * calls: the game feeds it keys and the pointer and draws what it lays out.
 */
public final class MainMenu {
    /**
     * The main page offers the campaign and one mode, RACE (labelled "Free flight": the gates at the
     * player's own pace). The other modes stay in GameMode for tunables.json, captures and the levels.
     */
    public enum Item { RESUME, CAMPAIGN, RACE, IK_TEST, SENSITIVITY, VOLUME, MUSIC, EFFECTS, QUIT, BACK, LEVEL, CLIP, ORBIT, IK_FLY }

    /**
     * Mouse sensitivity, a multiplier on all mouse motion in even steps of 2^(1/4) (19% each), so
     * every press of Left/Right feels the same size: step 0 is 1x (the tuned feel), MIN_STEP 0.125x
     * for a fast, high-DPI mouse, MAX_STEP 2.8x for a slow one.
     */
    public static final int MIN_STEP = -12, MAX_STEP = 6;
    public int sensStep;

    /**
     * Screen shake: every shake runs at half strength (the designer's pick, 2026-12-07; the menu's
     * slider for it was removed).
     */
    public static final float SHAKE = 0.5f;

    /**
     * The visual type Free flight flies in, an index into {@link Theme#ALL}: the player's own, like the sliders.
     * The Free flight row carries it (designer, 2026-12-09: "the look cycle applied to the free flight menu
     * option"): Left/Right or a click on its value steps it, Enter flies in it with its music; a level flies in its own look.
     */
    public int look;

    /** Step the look by d, wrapping; true if it changed. */
    public boolean cycleLook(int d) {
        int n = Theme.ALL.length, l = ((look + d) % n + n) % n;
        if (l == look) return false;
        look = l;
        return true;
    }

    /** True for rows that pick one of a few values (Left/Right, Enter or a click steps through them). */
    public static boolean isChoice(Item item) { return item == Item.ORBIT; }

    /** The Free flight row: Enter flies, Left/Right (or a click on its value, {@link #onLookValue}) steps the look. */
    public static boolean carriesLook(Item item) { return item == Item.RACE; }

    /** True if x (pixels) is on a look-carrying row's value, where a click steps the look instead of flying. */
    public boolean onLookValue(int i, float x) {
        return i >= 0 && i < items.size && carriesLook(items.get(i)) && x >= valueX0 && x <= panelX + panelW;
    }

    /** The IK test's 360 view: the camera circles the surfer (designer, 2026-12-08). */
    public boolean orbit;

    /** The player's volume sliders (Volume, Music, Effects rows). */
    public final Mix mix = new Mix();

    /** True for the rows that are sliders: mouse sensitivity and the three volumes. */
    public static boolean isSlider(Item item) {
        return item == Item.SENSITIVITY || item == Item.VOLUME || item == Item.MUSIC || item == Item.EFFECTS;
    }

    /** A slider row's current step. */
    public int step(Item item) {
        switch (item) {
            case SENSITIVITY: return sensStep;
            case VOLUME: return mix.master;
            case MUSIC: return mix.music;
            case EFFECTS: return mix.effects;
            default: throw new IllegalArgumentException(item + " is not a slider");
        }
    }

    public static int minStep(Item item) { return item == Item.SENSITIVITY ? MIN_STEP : 0; }

    public static int maxStep(Item item) { return item == Item.SENSITIVITY ? MAX_STEP : Mix.STEPS; }

    /** Set a slider row's step, clamped; true if it changed. */
    public boolean setStep(Item item, int step) {
        int s = MathUtils.clamp(step, minStep(item), maxStep(item));
        if (s == step(item)) return false;
        switch (item) {
            case SENSITIVITY: sensStep = s; break;
            case VOLUME: mix.master = s; break;
            case MUSIC: mix.music = s; break;
            case EFFECTS: mix.effects = s; break;
            default: throw new IllegalArgumentException(item + " is not a slider");
        }
        return true;
    }

    /** A slider row's value as the menu shows it. */
    public String sliderLabel(Item item) { return item == Item.SENSITIVITY ? label(sensStep) : Mix.label(step(item)); }

    /** A choice row's value as the menu shows it. */
    public String valueLabel(Item item) { return item == Item.ORBIT ? (orbit ? "On" : "Off") : carriesLook(item) ? Theme.ALL[look].label : ""; }

    public final Array<Item> items = new Array<>();
    /** Per row: the index into Level.ALL of a LEVEL row, else -1. */
    public final IntArray levelOf = new IntArray();
    /** Per row: the surfer clip (Surfer.CLIPS) of a CLIP row, else -1. */
    public final IntArray clipOf = new IntArray();
    /**
     * True while the menu shows the IK test (designer, 2026-12-08): Back, then one row per surfer clip; the
     * selected row plays on the surfer, framed close, right of the panel.
     */
    public boolean ikPage;
    /**
     * Whether the IK test row is offered: a dev page, hidden in the released game (itch submission, 2026-12-09);
     * the game turns it on with -PikTest=true when the surfer's file loaded.
     */
    public boolean ikTest;
    public int selected;
    /** The mode being flown, shown on its row; null before the first pick. */
    public GameMode playing;
    /** The level being flown (index into Level.ALL), or -1. */
    public int playingLevel = -1;
    /** True while the menu shows the campaign's level list rather than the main page. */
    public boolean levelsPage;
    /**
     * True for the boot menu (nothing flown yet): the panel sits at the left and the demo flight
     * plays in the space to its right.
     */
    public boolean title;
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
     * Resume. `level` is the level being flown, or -1. Free flight's row carries the look
     * (see {@link #look}).
     */
    public void open(boolean inGame, GameMode current, int level, boolean canQuit) {
        levelsPage = false;
        ikPage = false;
        title = !inGame;
        items.clear();
        levelOf.clear();
        clipOf.clear();
        if (inGame) items.add(Item.RESUME);
        items.addAll(Item.CAMPAIGN, Item.RACE);
        if (ikTest) items.add(Item.IK_TEST);
        items.add(Item.SENSITIVITY);
        items.addAll(Item.VOLUME, Item.MUSIC, Item.EFFECTS);
        if (canQuit) items.add(Item.QUIT);
        for (int i = 0; i < items.size; i++) { levelOf.add(-1); clipOf.add(-1); }
        playing = inGame && level < 0 ? current : null;   // a level shows on the Campaign row, not its mode's (null-safe: a file-only mode has no row)
        playingLevel = inGame ? level : -1;
        selected = inGame ? 0 : items.indexOf(Item.CAMPAIGN, true);
    }

    /** The campaign's page: Back, then one row per level; the next level to play is selected. */
    public void openLevels() {
        levelsPage = true;
        ikPage = false;
        items.clear();
        levelOf.clear();
        clipOf.clear();
        items.add(Item.BACK);
        levelOf.add(-1);
        clipOf.add(-1);
        for (int i = 0; i < Level.ALL.length; i++) { items.add(Item.LEVEL); levelOf.add(i); clipOf.add(-1); }
        int next = 0;   // the first open level not yet done, else the level flown, else the last open one
        while (next < Math.min(unlocked, Level.ALL.length) - 1 && done[next]) next++;
        if (playingLevel >= 0 && done[next]) next = playingLevel;
        selected = 1 + next;
    }

    /**
     * The IK test's page: Back, one row per surfer clip (`clips` of them), a row playing them all in turn with
     * cross-fades (its clip index is `clips`, see {@link #isSequence}), and the 360 view; the stance is selected.
     */
    public void openIkTest(int clips) {
        levelsPage = false;
        ikPage = true;
        items.clear();
        levelOf.clear();
        clipOf.clear();
        items.add(Item.BACK);
        levelOf.add(-1);
        clipOf.add(-1);
        for (int i = 0; i <= clips; i++) { items.add(Item.CLIP); levelOf.add(-1); clipOf.add(i); }
        items.add(Item.ORBIT);
        levelOf.add(-1);
        clipOf.add(-1);
        items.add(Item.IK_FLY);   // fly with the view close on her (designer, 2026-12-09)
        levelOf.add(-1);
        clipOf.add(-1);
        sequenceClip = clips;
        selected = 1;
    }

    /** The clip index of the IK test's "all, with transitions" row. */
    public int sequenceClip = -1;

    /** True for the row that plays every clip in turn. */
    public boolean isSequence(int clip) { return clip >= 0 && clip == sequenceClip; }

    /** The clip on row i, or -1. */
    public int clipAt(int row) { return row >= 0 && row < clipOf.size ? clipOf.get(row) : -1; }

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
    public boolean setStep(int step) { return setStep(Item.SENSITIVITY, step); }

    /** The sensitivity as the menu shows it, e.g. "100%". */
    public static String label(int step) { return Math.round(sensitivityOf(step) * 100f) + "%"; }

    /** The mode an item starts, or null (Resume, Quit). */
    public static GameMode modeOf(Item item) {
        return item == Item.RACE ? GameMode.RACE : null;
    }

    /**
     * A panel sized for a 1280x720 window and scaled with the height (1x to 2.5x), so it keeps its
     * proportions from 720p to 4K and never runs off a short window. Centred over a paused flight;
     * on the boot menu it sits 6% in from the left, leaving the right for the demo flight.
     */
    public void layout(int w, int h) {
        scale = MathUtils.clamp(h / 720f, 1f, 2.5f);
        panelW = Math.min(560f * scale, w - 32f);
        rowH = (levelsPage ? 52f : 44f) * scale;   // main page rows are one line
        headerH = 84f * scale;
        footerH = 54f * scale;
        panelH = headerH + items.size * rowH + footerH;
        if (panelH > h - 32f) {   // a very short window: shrink everything to fit
            float k = (h - 32f) / panelH;
            scale *= k; rowH *= k; headerH *= k; footerH *= k; panelH = h - 32f;
        }
        panelX = title || ikPage ? Math.max(16f, Math.min(w * 0.06f, w - 16f - panelW)) : (w - panelW) / 2f;
        panelY = (h - panelH) / 2f;
        float pad = 24f * scale;
        trackX0 = panelX + panelW * 0.52f;
        trackX1 = panelX + panelW - pad - 64f * scale;   // room for "283%" to its right
        valueX0 = panelX + panelW * 0.6f;
    }

    // The sliders' track, from the last layout() call (x in pixels; y is each slider row's middle).
    public float trackX0, trackX1;
    /** Left edge of the Free flight row's look value ("<   Day   >", drawn right-aligned in the panel). */
    public float valueX0;

    /** Where a slider row's step sits on the track. */
    public float stepX(Item item, int step) {
        int lo = minStep(item), hi = maxStep(item);
        return trackX0 + (trackX1 - trackX0) * (step - lo) / (float) (hi - lo);
    }

    /** A slider row's step nearest x on the track (beyond its ends: the end). */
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
    /**
     * True if a click at x on row i starts or resumes a flight (the web build grabs the pointer only on such a click);
     * on Free flight's look value it steps the look instead.
     */
    public boolean startsFlight(int i, float x) { return !onLookValue(i, x) && startsFlight(i); }

    /** Whether row i flies when picked by key, or by a click anywhere off a look value. */
    public boolean startsFlight(int i) {
        if (i < 0 || i >= items.size) return false;
        Item item = items.get(i);
        return item == Item.RESUME || item == Item.RACE || item == Item.IK_FLY || item == Item.LEVEL && isUnlocked(levelAt(i));
    }

    public int itemAt(float x, float y) {
        if (x < panelX || x > panelX + panelW) return -1;
        for (int i = 0; i < items.size; i++) {
            float y0 = rowY(i);
            if (y >= y0 && y < y0 + rowH) return i;
        }
        return -1;
    }
}
