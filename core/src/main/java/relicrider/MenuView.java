package relicrider;

import static relicrider.Palette.*;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Align;

/**
 * The main menu over the dimmed, paused world (at boot: beside the demo flight): title, one row per choice (a level adds one line
 * on what it is; nothing else explains itself), the selected row lit with an accent bar, the
 * keys that aren't obvious along the bottom. The rows and their state are {@link MainMenu}'s.
 */
final class MenuView {
    private final RelicRiderGame g;
    private final Color tmpC = new Color();

    MenuView(RelicRiderGame g) { this.g = g; }

    void draw() {
        MainMenu menu = g.menu;
        Overlay o = g.overlay;
        ShapeRenderer shapes = o.shapes;
        SpriteBatch batch = o.batch;
        Fonts fonts = o.fonts;
        SurferRig rig = g.rig;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        menu.layout(w, h);
        float k = menu.scale, pad = 28f * k, r = 14f * k;
        Matrix4 screen = o.screen();
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(screen);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (menu.title) {   // the demo plays on the right: dim behind the panel only, fading out across the screen
            Color clear = tmpC.set(MENU_DIM.r, MENU_DIM.g, MENU_DIM.b, 0f);
            float edge = menu.panelX + menu.panelW;
            shapes.setColor(MENU_DIM);
            shapes.rect(0, 0, edge, h);
            shapes.rect(edge, 0, w - edge, h, MENU_DIM, clear, clear, MENU_DIM);
        } else {
            shapes.setColor(MENU_DIM);
            shapes.rect(0, 0, w, h);
        }
        o.roundRect(menu.panelX, menu.panelY, menu.panelW, menu.panelH, r, MENU_PANEL);
        float y0 = menu.rowY(menu.selected);
        o.roundRect(menu.panelX + 8f * k, y0 + 3f * k, menu.panelW - 16f * k, menu.rowH - 6f * k, 9f * k, MENU_ROW);
        o.roundRect(menu.panelX + 8f * k, y0 + 14f * k, 4f * k, menu.rowH - 28f * k, 2f * k, MENU_ACCENT);
        for (int i = 0; i < menu.items.size; i++) {   // sliders: a track, filled up to the knob
            MainMenu.Item item = menu.items.get(i);
            if (!MainMenu.isSlider(item)) continue;
            float cy = menu.rowY(i) + menu.rowH / 2f, th = 4f * k, knob = menu.stepX(item, menu.step(item));
            boolean lit = i == menu.selected;
            o.roundRect(menu.trackX0, cy - th / 2f, menu.trackX1 - menu.trackX0, th, th / 2f, tmpC.set(MENU_MUTED).mul(0.45f, 0.45f, 0.45f, 1f));
            o.roundRect(menu.trackX0, cy - th / 2f, Math.max(th, knob - menu.trackX0), th, th / 2f, lit ? MENU_ACCENT : MENU_MUTED);
            if (item == MainMenu.Item.SENSITIVITY) {
                shapes.setColor(MENU_MUTED);   // a tick at 100%, the tuned feel
                shapes.rect(menu.stepX(item, 0) - k, cy - 9f * k, 2f * k, 18f * k);
            }
            shapes.setColor(lit ? MENU_ACCENT : MENU_TEXT);
            shapes.circle(knob, cy, 8f * k, 20);
        }
        shapes.end();

        batch.setProjectionMatrix(screen);
        batch.begin();
        fonts.begin(batch);
        fonts.outline(0f);   // on the panel, no outline needed
        float left = menu.panelX + pad, top = menu.panelY + menu.panelH;
        int doneCount = 0;
        for (boolean d : menu.done) if (d) doneCount++;
        fonts.draw(batch, fonts.display, menu.levelsPage ? "Campaign" : menu.ikPage ? "IK test" : "Relic Rider", left - 2f * k, top - 18f * k, 50f * k, MENU_TEXT, Align.left);
        // Every row's texts share one baseline (sizes differ, so each is drawn at baseline + its cap height); a level's
        // name and blurb are one block centred in the row. Levels hang their number left of a column the name and blurb
        // share, and right-align the status (best, new, locked) at the edge with the look left-aligned in a column before it.
        float nameS = 22f * k, smallS = 15f * k, valueS = 18f * k, lineStep = 23f * k, right = menu.panelX + menu.panelW - pad;
        float capName = fonts.capHeight(fonts.ui, nameS);
        float numW = 0f, statusW = 0f, lookW = 0f;
        for (int li = 0; li < Level.ALL.length; li++) {
            numW = Math.max(numW, fonts.width(fonts.ui, Integer.toString(Level.ALL[li].number), nameS));
            statusW = Math.max(statusW, fonts.width(fonts.ui, levelStatus(li), smallS));
            lookW = Math.max(lookW, fonts.width(fonts.ui, Level.ALL[li].look.label, smallS));
        }
        float nameX = left + numW + 12f * k, lookX = right - statusW - 18f * k - lookW;
        for (int i = 0; i < menu.items.size; i++) {
            MainMenu.Item item = menu.items.get(i);
            GameMode md = MainMenu.modeOf(item);
            int li = menu.levelAt(i);
            Level lv = li >= 0 ? Level.ALL[li] : null;
            boolean locked = lv != null && !menu.isUnlocked(li);
            boolean slider = MainMenu.isSlider(item), sel = i == menu.selected;
            int ci = menu.clipAt(i);
            String name = lv != null ? lv.name : md != null ? md.label
                    : ci >= 0 ? (menu.isSequence(ci) ? "All, with transitions" : Surfer.LABELS[ci])
                    : item == MainMenu.Item.ORBIT ? "360 view"
                    : item == MainMenu.Item.IK_FLY ? "Fly, close view"
                    : item == MainMenu.Item.IK_TEST ? "IK test" : item == MainMenu.Item.RESUME ? "Resume"
                    : item == MainMenu.Item.CAMPAIGN ? "Campaign" : item == MainMenu.Item.BACK ? "Back"
                    : item == MainMenu.Item.SENSITIVITY ? "Mouse sensitivity"
                    : item == MainMenu.Item.VOLUME ? "Volume"
                    : item == MainMenu.Item.MUSIC ? "Music" : item == MainMenu.Item.EFFECTS ? "Effects" : "Quit";
            String blurb = lv != null ? lv.blurb : null;   // only levels say what they are; settings speak for themselves
            float mid = menu.rowY(i) + menu.rowH / 2f;
            float base = blurb != null ? mid + (lineStep - capName) / 2f : mid - capName / 2f;   // the name's baseline
            Color nameC = locked ? MENU_MUTED : sel ? MENU_ACCENT : MENU_TEXT;
            if (lv != null) fonts.draw(batch, fonts.ui, Integer.toString(lv.number), left + numW, fonts.onBaseline(fonts.ui, base, nameS), nameS, nameC, Align.right);
            fonts.draw(batch, fonts.ui, name, lv != null ? nameX : left, fonts.onBaseline(fonts.ui, base, nameS), nameS, nameC, Align.left);
            if (blurb != null) fonts.draw(batch, fonts.ui, blurb, nameX, fonts.onBaseline(fonts.ui, base - lineStep, smallS), smallS, MENU_MUTED, Align.left);
            if (slider) fonts.draw(batch, fonts.ui, menu.sliderLabel(item), menu.trackX1 + 16f * k,
                    fonts.onBaseline(fonts.ui, base, valueS), valueS, sel ? MENU_ACCENT : MENU_TEXT, Align.left);
            float valueW = 0f;   // a choice's "<   value   >" at the right; a tag sits left of it
            if (MainMenu.isChoice(item) || MainMenu.carriesLook(item)) {
                String v = "<   " + menu.valueLabel(item) + "   >";
                fonts.draw(batch, fonts.ui, v, right, fonts.onBaseline(fonts.ui, base, valueS), valueS, sel ? MENU_ACCENT : MENU_TEXT, Align.right);
                valueW = fonts.width(fonts.ui, v, valueS) + 20f * k;
            }
            if (lv != null) {
                Color tagC = !locked && !menu.done[li] ? MENU_ACCENT : MENU_MUTED;
                fonts.draw(batch, fonts.ui, levelStatus(li), right, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.right);
                fonts.draw(batch, fonts.ui, lv.look.label, lookX, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.left);
                if (li == menu.playingLevel) fonts.draw(batch, fonts.ui, "flying now", lookX - 18f * k, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.right);
                continue;
            }
            String tag = md != null ? (md == menu.playing ? "flying now" : "")
                    : item == MainMenu.Item.CAMPAIGN ? (menu.playingLevel >= 0 ? "flying now     " : "") + doneCount + "/" + Level.ALL.length + " done"
                    : ci >= 0 ? rig.clipTag(ci, menu.isSequence(ci))
                    : "";
            if (!tag.isEmpty()) fonts.draw(batch, fonts.ui, tag, right - valueW, fonts.onBaseline(fonts.ui, base, smallS), smallS, MENU_MUTED, Align.right);
        }
        String keys = MainMenu.isSlider(menu.current()) ? "Left/Right to set"
                : MainMenu.isChoice(menu.current()) ? "Left/Right to change"
                : MainMenu.carriesLook(menu.current()) ? "Enter to fly     Left/Right: look"
                : menu.levelsPage ? "1-9 or Enter to fly     Esc back"
                : menu.ikPage ? "Up/Down to pick, Enter to replay     Esc back"
                : "Enter to fly";
        fonts.draw(batch, fonts.ui, keys + (g.inGame && !menu.levelsPage && !menu.ikPage ? "     Esc to resume" : ""), left, menu.panelY + menu.footerH / 2f + 9f * k, 15f * k, MENU_MUTED, Align.left);
        fonts.outline(0.55f);
        fonts.end(batch);
        batch.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** A level's status on the campaign page: its best time, "new" once unlocked, else "locked". */
    private String levelStatus(int li) {
        return !g.menu.isUnlocked(li) ? "locked" : g.menu.done[li] ? "best " + HudView.clock(g.levelBest[li]) : "new";
    }
}
