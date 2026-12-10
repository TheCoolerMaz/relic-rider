package relicrider;

import static relicrider.Palette.*;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.reflect.ClassReflection;
import com.badlogic.gdx.utils.reflect.Field;
import com.badlogic.gdx.utils.reflect.ReflectionException;

/**
 * The flight's HUD (ui-design: one hero per mode, quiet labels, text outlined over the world): speed and altitude,
 * the mode's panel (race, dogfight, endless run; a level's text comes from {@link LevelView}), the latest message,
 * the controls strip for the first seconds, and the F3 debug readout. Reads the game's state.
 */
final class HudView {
    private final RelicRiderGame g;
    /** The latest event's message and how long it still shows (s). */
    String status = "";
    float statusTime;
    /** The controls strip shows for this long after a mode starts. */
    float hintTime = 9f;
    private boolean debugHud = Boolean.getBoolean("relicrider.debug");
    /** Captures: -Phud=false leaves out the HUD and markers (cover art and screenshots for the store page). */
    final boolean shown = !"false".equals(System.getProperty("relicrider.hud"));
    private final Color tmpC = new Color();

    /** The controls, as key caps along the bottom left. */
    private static final String[][] KEYS_DOGFIGHT = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"Click", "Fire"}, {"R", "Restart"}, {"Esc", "Menu"}},
            KEYS_RESTART = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"R", "Restart"}, {"Esc", "Menu"}},
            KEYS_RESET = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"R", "Reset"}, {"Esc", "Menu"}};
    private static final float DEBUG_W = 700f, DEBUG_LINE = 15f;

    HudView(RelicRiderGame g) { this.g = g; }

    /** Show a message top centre for 3 s (and log it). */
    void flash(String msg) { status = msg; statusTime = 3f; Gdx.app.log("RelicRider", msg); }

    void draw(float delta) {
        Overlay o = g.overlay;
        ShapeRenderer shapes = o.shapes;
        SpriteBatch batch = o.batch;
        Fonts fonts = o.fonts;
        FlightModel board = g.board;
        Tunables tunables = g.tunables;
        Dogfight dogfight = g.dogfight;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        float k = Overlay.hudScale(h), m = 24f * k;
        Matrix4 screen = o.screen();
        shapes.setProjectionMatrix(screen);
        batch.setProjectionMatrix(screen);
        if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) debugHud = !debugHud;
        hintTime = Math.max(0f, hintTime - delta);
        if (statusTime > 0) statusTime -= delta;

        // Bars and chips first (shapes), then every word on top (one text pass).
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        float speedFill = board.speed / Math.max(1f, tunables.maxThrust);
        float sw = 220f * k, sx0 = w / 2f - sw / 2f, sy0 = m;
        o.meter(sx0, sy0, sw, 5f * k, speedFill, g.input.thrust ? MENU_ACCENT : HUD_MUTED);
        float panelY = h - m - (g.level != null ? 28f * k : 0f);   // a level's name sits above its panel
        if (dogfight != null && showMeters()) {
            float health = MathUtils.clamp(dogfight.hp / Math.max(1f, tunables.playerHp), 0f, 1f);
            float heat = MathUtils.clamp(dogfight.gun.heat / Math.max(0.01f, tunables.gunHeatTime), 0f, 1f);
            float bx = m + 64f * k, bw = 150f * k;   // clear of the widest label, "Health"
            o.meter(bx, panelY - 104f * k, bw, 7f * k, health, health > 0.35f ? HUD_GOOD : HUD_BAD);
            o.meter(bx, panelY - 128f * k, bw, 7f * k, heat, dogfight.gun.overheated() ? HUD_BAD : MENU_ACCENT);
        }
        float hintA = MathUtils.clamp(hintTime / 1.5f, 0f, 1f);
        if (hintA > 0f) keyChips(w, k, hintA, true);
        if (debugHud) o.roundRect(w - m - DEBUG_W * k - 8f * k, h - m - debugHeight(k) - 8f * k, DEBUG_W * k + 16f * k,
                debugHeight(k) + 16f * k, 8f * k, g.theme.hudDebug);
        shapes.end();

        batch.begin();
        fonts.begin(batch);
        // Speed (always) and altitude: bottom centre, above the speed bar.
        String spd = String.valueOf(Math.round(board.speed));
        float numW = fonts.width(fonts.display, spd, 46f * k);
        fonts.draw(batch, fonts.display, spd, w / 2f + numW / 2f - 26f * k, sy0 + 62f * k, 46f * k, HUD_TEXT, Align.right);
        fonts.draw(batch, fonts.ui, "m/s", w / 2f + numW / 2f - 20f * k, sy0 + 44f * k, 17f * k, HUD_MUTED, Align.left);
        // In the ceiling's band (where climbs start to flatten) the label says so, in the accent.
        boolean thin = tunables.ceiling > 0f && tunables.dogfight && board.altitude > tunables.ceiling - tunables.ceilingBand;
        fonts.draw(batch, fonts.ui, thin ? "ceiling " + Math.round(tunables.ceiling) + " m" : "alt", sx0 + sw + 16f * k, sy0 + 34f * k,
                14f * k, thin ? MENU_ACCENT : HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.ui, Math.round(Math.max(0f, board.altitude - FlightModel.GROUND_CLEARANCE)) + " m",
                sx0 + sw + 16f * k, sy0 + 18f * k, 19f * k, thin ? MENU_ACCENT : HUD_TEXT, Align.left);
        if (Math.abs(board.slipDeg) >= 3f)
            fonts.draw(batch, fonts.ui, "slip " + Math.round(Math.abs(board.slipDeg)) + "°", sx0 - 16f * k, sy0 + 18f * k, 17f * k, HUD_MUTED, Align.right);

        if (g.race != null) drawRacePanel(m, panelY, k);
        if (g.endless != null) drawEndlessPanel(m, panelY, k);
        else if (dogfight != null) drawDogfightPanel(m, panelY, k);
        if (g.levelRun != null) {
            float oy = panelY - (g.race != null ? 128f : dogfight != null ? (showMeters() ? 152f : 76f) : 76f) * k;
            if (!g.levelRun.complete) {   // what to do (accent), then the rings left (green), each on its own short line
                String obj = g.levelView.objective();
                if (!obj.isEmpty()) { fonts.draw(batch, fonts.ui, obj, m, oy, 16f * k, MENU_ACCENT, Align.left); oy -= 22f * k; }
                if (g.levelRun.heals.size > 0)
                    fonts.draw(batch, fonts.ui, "Mending rings: " + g.levelRun.healsLeft() + " left", m, oy, 16f * k, HUD_GOOD, Align.left);
            }
            g.levelView.drawText(w, h, k, m, delta);
        }

        // The latest event, top centre, fading out over its last 0.6 s.
        if (statusTime > 0 && !status.isEmpty()) {
            float a = MathUtils.clamp(statusTime / 0.6f, 0f, 1f);
            fonts.draw(batch, fonts.display, sentence(status), w / 2f, h - m - 4f * k, 28f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
        }
        if (!Gdx.input.isCursorCatched() && g.shotPath == null && g.script == null)
            fonts.draw(batch, fonts.display, "Click to fly", w / 2f, h / 2f - 60f * k, 30f * k, HUD_TEXT, Align.center);
        if (hintA > 0f) keyChips(w, k, hintA, false);
        if (debugHud) drawDebugText(w, h, k, m);
        fonts.end(batch);
        batch.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** Lap clock (the hero), gate and distance, last and best laps: top left. */
    private void drawRacePanel(float x, float top, float k) {
        Race race = g.race;
        RaceTrack track = g.track;
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        RaceTrack.Gate gate = track.gates.get(race.next);
        int n = race.next == 0 && race.timing ? track.gates.size : race.next + (race.timing ? 0 : 1);
        fonts.draw(batch, fonts.ui, "Lap", x, top, 16f * k, HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.display, race.timing ? clock(race.lapTime(g.stepCount * RelicRiderGame.STEP)) : "Ready", x, top - 18f * k, 46f * k, HUD_TEXT, Align.left);
        float gw = fonts.draw(batch, fonts.ui, "Gate " + n + "/" + track.gates.size, x, top - 72f * k, 20f * k, HUD_TEXT, Align.left);
        fonts.draw(batch, fonts.ui, Math.round(gate.centre.dst(g.board.pos)) + " m", x + gw + 12f * k, top - 72f * k, 20f * k, HUD_MUTED, Align.left);
        float par = g.levelPar;
        String times = "Last " + clock(race.lastLap) + "     Best " + clock(race.bestLap) + (par > 0f ? "     Par " + clock(par) : "");
        fonts.draw(batch, fonts.ui, race.timing ? times : "Fly through the green gate to start" + (par > 0f ? "     Par " + clock(par) : ""),
                x, top - 100f * k, 16f * k, HUD_MUTED, Align.left);
    }

    /** Why the player went down, as the banner (long) and the panel's headline say it. */
    String downWhy(boolean full) {
        Dogfight dogfight = g.dogfight;
        return dogfight.downCause == Dogfight.DOWN_RAM ? (full ? "Rammed by a pursuer" : "Rammed")
                : dogfight.downCause == Dogfight.DOWN_CRASH ? "Crashed" : "Shot down";
    }

    /** Wave or turret count (the hero), the clock, and the health and gun meters: top left. */
    private void drawDogfightPanel(float x, float top, float k) {
        Dogfight dogfight = g.dogfight;
        Level level = g.level;
        LevelRun levelRun = g.levelRun;
        Tunables tunables = g.tunables;
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        String hero, sub;
        Color heroC = HUD_TEXT;
        boolean whole = level != null && (level.kind == Level.Kind.DOGFIGHT || level.relic == Level.Relic.HEIST);
        if (dogfight.dead && !dogfight.ceaseFire) { hero = downWhy(false); sub = whole ? "The level restarts" : "The wave restarts"; heroC = HUD_BAD; }
        else if (levelRun != null && levelRun.complete) {
            hero = "Complete";
            heroC = HUD_GOOD;
            sub = clock(levelRun.result) + "     Best " + clock(g.levelBest[level.number - 1]);
        } else if (dogfight.cleared && levelRun != null) {   // the heist: hunters down, the core still to bring home
            hero = "Hunters down";
            heroC = HUD_GOOD;
            sub = clock(levelRun.time);
        } else if (dogfight.wavesHeld) {
            hero = "Turrets " + dogfight.turretsAlive() + "/" + dogfight.turretCount();
            sub = clock(levelRun != null ? levelRun.time : dogfight.time);
        } else if (dogfight.cleared) {
            hero = "Cleared";
            heroC = HUD_GOOD;
            sub = clock(dogfight.lastTime) + "     Best " + clock(dogfight.best) + "     R to fly it again";
        } else if (tunables.pursuit) {
            hero = "Wave " + dogfight.wave + "/" + tunables.pursuitWaves;
            sub = dogfight.spawnPending ? "Next wave in " + (int) Math.ceil(dogfight.waveTimer) + " s"
                    : dogfight.pursuersAlive() + (dogfight.pursuersAlive() == 1 ? " pursuer left" : " pursuers left");
        } else {
            boolean balloons = dogfight.turretCount() == 0 && dogfight.balloonCount() > 0;
            hero = level != null && level.relic == Level.Relic.RELAYS
                    ? (levelRun.sealed(dogfight) ? "Relays " + levelRun.relaysLit() + "/" + levelRun.relays.size : "Seal broken")
                    : balloons ? "Balloons " + dogfight.balloonsAlive() + "/" + dogfight.balloonCount()
                    : "Turrets " + dogfight.turretsAlive() + "/" + dogfight.turretCount();
            float best = level != null ? g.levelBest[level.number - 1] : dogfight.best;
            sub = clock(levelRun != null ? levelRun.time : dogfight.time) + "     Best " + clock(best);
        }
        fonts.draw(batch, fonts.display, hero, x, top, 38f * k, heroC, Align.left);
        if (tunables.pursuit && !dogfight.dead && !dogfight.cleared && !dogfight.wavesHeld) sub += "     " + clock(levelRun != null ? levelRun.time : dogfight.time);
        fonts.draw(batch, fonts.ui, sub, x, top - 46f * k, 17f * k, HUD_MUTED, Align.left);
        drawMeterLabels(x, top, k);
    }

    /** Score and combo (the hero), the next gate, its distance and the best: top left, the meters under them. */
    private void drawEndlessPanel(float x, float top, float k) {
        Endless endless = g.endless;
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        if (g.dogfight.dead) {
            fonts.draw(batch, fonts.display, downWhy(false), x, top, 38f * k, HUD_BAD, Align.left);
            fonts.draw(batch, fonts.ui, "Combo lost     Score " + (int) endless.score, x, top - 46f * k, 17f * k, HUD_MUTED, Align.left);
            return;
        }
        fonts.draw(batch, fonts.ui, "Score", x, top, 16f * k, HUD_MUTED, Align.left);
        float sw = fonts.draw(batch, fonts.display, String.valueOf((int) endless.score), x, top - 18f * k, 38f * k, HUD_TEXT, Align.left);
        if (endless.combo > 1f) fonts.draw(batch, fonts.display, combo(endless.combo), x + sw + 14f * k, top - 18f * k, 38f * k, MENU_ACCENT, Align.left);
        RaceTrack.Gate gate = endless.gate(endless.next);
        fonts.draw(batch, fonts.ui, "Gate " + (endless.next + 1) + "     " + Math.round(gate.centre.dst(g.board.pos)) + " m     Best " + (int) endless.best,
                x, top - 64f * k, 17f * k, HUD_MUTED, Align.left);
        drawMeterLabels(x, top, k);
    }

    /** "x2.5", "x3": the combo as the panel and the flashes say it. */
    static String combo(float c) {
        return Math.abs(c - Math.round(c)) < 0.01f ? "x" + Math.round(c) : String.format(java.util.Locale.ROOT, "x%.1f", c);
    }

    /** The health and gun meters' labels (the bars are drawn in the shapes pass), while they show. */
    private void drawMeterLabels(float x, float top, float k) {
        if (!showMeters()) return;
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        fonts.draw(batch, fonts.ui, "Health", x, top - 92f * k, 16f * k, HUD_MUTED, Align.left);
        boolean hot = g.dogfight.gun.overheated();
        fonts.draw(batch, fonts.ui, "Gun", x, top - 116f * k, 16f * k, hot ? HUD_BAD : HUD_MUTED, Align.left);
        if (hot) fonts.draw(batch, fonts.ui, "Overheated", x + 226f * k, top - 116f * k, 16f * k, HUD_BAD, Align.left);
    }

    /** Health and gun meters show while there is fighting to do (a heist keeps them until the core is home). */
    private boolean showMeters() {
        Dogfight dogfight = g.dogfight;
        if (dogfight == null || dogfight.dead) return false;
        if (g.levelRun != null) return !g.levelRun.complete;
        return !dogfight.cleared;
    }

    /**
     * The controls, as key caps along the bottom left, for the first seconds of a flight. Called
     * twice: the caps in the shapes pass, their words in the text pass.
     */
    private void keyChips(int w, float k, float alpha, boolean caps) {
        Overlay o = g.overlay;
        Fonts fonts = o.fonts;
        String[][] keys = g.dogfight != null ? KEYS_DOGFIGHT : g.race != null || g.level != null ? KEYS_RESTART : KEYS_RESET;
        float total = 0f;   // shrink the strip to fit a narrow window
        for (String[] kv : keys)
            total += fonts.width(fonts.ui, kv[0], 15f * k) + 23f * k + fonts.width(fonts.ui, kv[1], 16f * k) + 18f * k;
        float y = 24f * k + 84f * k;
        k *= Math.min(1f, (w - 48f * k) / total);
        float x = 24f * k, ch = 24f * k, gap = 18f * k;
        for (String[] kv : keys) {
            float kw = fonts.width(fonts.ui, kv[0], 15f * k) + 16f * k;
            if (caps) o.roundRect(x, y, kw, ch, 5f * k, tmpC.set(g.theme.hudChip).mul(1f, 1f, 1f, alpha));
            else {
                fonts.draw(o.batch, fonts.ui, kv[0], x + kw / 2f, y + ch - 4f * k, 15f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, alpha), Align.center);
            }
            float lw = fonts.width(fonts.ui, kv[1], 16f * k);
            if (!caps) fonts.draw(o.batch, fonts.ui, kv[1], x + kw + 7f * k, y + ch - 3f * k, 16f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, alpha), Align.left);
            x += kw + 7f * k + lw + gap;
        }
    }

    /** The debug panel's height: three readout lines and the tunables six to a line. */
    private float debugHeight(float k) {
        int fields = ClassReflection.getFields(Tunables.class).length;
        return (3 + (fields + 5) / 6) * DEBUG_LINE * k;
    }

    /** F3: the flight readout, mouse calibration and every tunable, for playtest notes and screenshots (top right). */
    private void drawDebugText(int w, int h, float k, float m) {
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        FlightModel board = g.board;
        BoardInput input = g.input;
        float x = w - m - DEBUG_W * k, y = h - m, size = 13f * k, line = DEBUG_LINE * k;
        m = x;
        String flags = (board.onGround ? "  GROUND" : "") + (input.thrust ? "  THRUST" : "") + (input.tail < 0 ? "  A" : input.tail > 0 ? "  D" : "");
        String[] head = {
                String.format("speed %.0f m/s   climb %+.0f m/s   alt %.0f m   pitch %+.0f   roll %+.0f   slip %.0f   resets %d   fps %d%s",
                        board.speed, board.climbRate, board.altitude - FlightModel.GROUND_CLEARANCE, board.pitchDeg, board.rollDeg,
                        board.slipDeg, g.resets, Gdx.graphics.getFramesPerSecond(), flags),
                String.format("mouse since R: x %.0f  y %.0f  (to the board: x %.0f)    %s  [F8 switch]",
                        g.mouseTravel, g.mouseTravelY, g.mouseApplied, g.mouse.mode()),
                "F5 reload tunables.json    F3 hide this"};
        for (String l : head) { fonts.draw(batch, fonts.ui, l, m, y, size, HUD_TEXT, Align.left); y -= line; }
        // libGDX's reflection, not java.lang.reflect, so the browser build can list them too.
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Field f : ClassReflection.getFields(Tunables.class)) {
            try {
                Object v = f.get(g.tunables);
                sb.append(f.getName()).append(' ').append(v instanceof Float ? trim((Float) v) : v);
            } catch (ReflectionException ignored) { }
            if (++n % 6 == 0) { fonts.draw(batch, fonts.ui, sb, m, y, size * 0.92f, HUD_MUTED, Align.left); y -= line; sb.setLength(0); }
            else sb.append("   ");
        }
        if (sb.length() > 0) fonts.draw(batch, fonts.ui, sb, m, y, size * 0.92f, HUD_MUTED, Align.left);
    }

    private static String sentence(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static final StringBuilder clockText = new StringBuilder(12);

    /** m:ss.cc from whole centiseconds: no locale (a German system wrote 1:05,23), no 0:60.00, no format per frame. */
    static String clock(float s) {
        if (s < 0) return "—";
        int cs = Math.round(s * 100f), sec = cs / 100 % 60, c = cs % 100;
        StringBuilder b = clockText;
        b.setLength(0);
        b.append(cs / 6000).append(':');
        if (sec < 10) b.append('0');
        b.append(sec).append('.');
        if (c < 10) b.append('0');
        return b.append(c).toString();
    }

    private static String trim(float v) {
        return v == (int) v ? Integer.toString((int) v) : Float.toString(v);
    }
}
