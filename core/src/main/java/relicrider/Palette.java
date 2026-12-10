package relicrider;

import com.badlogic.gdx.graphics.Color;

/**
 * The view's shared colours: the HUD's and menu's (text, muted text, accent amber, good green, danger red, dark-glass
 * panels), set from the look by {@link #apply}, and the fixed colours of gates and a level's healing rings. View only.
 */
final class Palette {
    private Palette() { }

    static final Color HUD_TEXT = new Color(0.97f, 0.98f, 1f, 1f), HUD_MUTED = new Color(0.84f, 0.89f, 0.96f, 0.9f),
            HUD_GOOD = new Color(0.45f, 0.95f, 0.5f, 1f), HUD_BAD = new Color(1f, 0.38f, 0.3f, 1f),
            HUD_TRACK = new Color(0.05f, 0.08f, 0.13f, 0.5f);
    static final Color MENU_DIM = new Color(0.03f, 0.05f, 0.08f, 0.55f), MENU_PANEL = new Color(0.09f, 0.11f, 0.15f, 0.94f),
            MENU_ROW = new Color(0.17f, 0.21f, 0.28f, 1f), MENU_ACCENT = new Color(1f, 0.72f, 0.2f, 1f),
            MENU_TEXT = new Color(0.95f, 0.96f, 0.98f, 1f), MENU_MUTED = new Color(0.66f, 0.71f, 0.79f, 1f);
    static final Color GATE_NEXT = new Color(0.2f, 0.95f, 0.3f, 1f), GATE_START = new Color(1f, 0.85f, 0.1f, 1f),
            GATE_AHEAD = new Color(0.95f, 0.95f, 0.95f, 1f), GATE_DONE = new Color(0.45f, 0.45f, 0.5f, 1f);
    static final Color HEAL = new Color(0.3f, 1f, 0.45f, 1f), SPENT = new Color(0.22f, 0.24f, 0.27f, 1f);

    /** The look's HUD and menu colours. */
    static void apply(Theme t) {
        HUD_TEXT.set(t.hudText); HUD_MUTED.set(t.hudMuted); HUD_GOOD.set(t.hudGood); HUD_BAD.set(t.hudBad);
        HUD_TRACK.set(t.hudTrack); MENU_ACCENT.set(t.hudAccent); MENU_DIM.set(t.menuDim); MENU_PANEL.set(t.menuPanel);
        MENU_ROW.set(t.menuRow); MENU_TEXT.set(t.menuText); MENU_MUTED.set(t.menuMuted);
    }
}
