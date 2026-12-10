package relicrider;

import static relicrider.Palette.*;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * A campaign level as drawn and told (levels-brief.md): its healing and relay rings, the heist's beacon, the relic
 * core in its gyroscope, shield and column of light, their halos and screen markers, what the level's events look
 * and sound like, and its text (name, objective, the intro and result cards). Reads the game's state; owns its models.
 */
final class LevelView implements Disposable {
    /** The shield's own emerald light, so it reads at night. */
    private static final Color SHIELD_GLOW = new Color(0.05f, 0.22f, 0.13f, 1f);
    private final RelicRiderGame g;
    private final Array<Model> models = new Array<>(), ringModels = new Array<>();
    private final ModelInstance coreInst, shieldInst, beamInst;
    private final ModelInstance[] gyro = new ModelInstance[2], homeGyro = new ModelInstance[2];
    /** The level's healing and relay rings, then the heist's beacon: the scenery ring's shape, scaled to each pass radius. */
    private final Array<ModelInstance> ringInsts = new Array<>();
    private ModelInstance homeInst;
    /** The level's intro card shows for this long (s), fading over its last second. */
    float introTime;
    private float homeMarkX, homeMarkY;   // where the beacon's marker was drawn this frame (its label follows it)
    private boolean homeMarked, homeBeside;
    private final Vector3 homeRight = new Vector3(), marker = new Vector3();
    private final Vector3 sp = new Vector3(), tmpV = new Vector3(), hf = new Vector3(), bx = new Vector3(), bz = new Vector3();
    private final Color tmpC = new Color();

    /** `art`: the art pass's props replace the plain shapes (false with -Pkit=false). */
    LevelView(RelicRiderGame g, boolean art) {
        this.g = g;
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        Model sphereModel = Meshes.glowSphere(mb, pn);
        models.add(sphereModel);
        // The relic's gyroscope: the scenery ring's torus.
        mb.begin();
        MeshPartBuilder orp = mb.part("objring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
        Meshes.torus(orp, (SkyWorld.RING_OUTER + SkyWorld.RING_INNER) / 2f, (SkyWorld.RING_OUTER - SkyWorld.RING_INNER) / 2f, 40, 10);
        Model objRingModel = mb.end();
        models.add(objRingModel);
        coreInst = new ModelInstance(Props.load("core", sphereModel, art, models));
        shieldInst = new ModelInstance(Props.load("shield", sphereModel, art, models));
        // A column of light over the core (and the heist's beacon): the landmark seen from kilometres out.
        Model beam = mb.createBox(1f, 1f, 1f, new Material(ColorAttribute.createDiffuse(Color.WHITE),
                ColorAttribute.createEmissive(Color.BLACK), new BlendingAttribute(0.4f)), pn);
        models.add(beam);
        beamInst = new ModelInstance(Props.load("beam", beam, art, models));
        Model gyroModel = Props.load("gyro", objRingModel, art, models);
        for (int i = 0; i < gyro.length; i++) gyro[i] = new ModelInstance(gyroModel);
        for (int i = 0; i < homeGyro.length; i++) homeGyro[i] = new ModelInstance(gyroModel);
    }

    /** The level's rings and the beacon in the look's ring shape. */
    void buildRings(RingShape shape) {
        for (Model m : ringModels) m.dispose();
        ringModels.clear();
        ringInsts.clear();
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        mb.begin();
        MeshPartBuilder lp = mb.part("objring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
        Meshes.ring(lp, shape, shape.openingWithin(SkyWorld.RING_OUTER, RingView.RING_BAR) + RingView.RING_BAR / 2f, RingView.RING_BAR / 2f, 40, 10);
        Model levelRing = mb.end();
        ringModels.add(levelRing);
        homeInst = new ModelInstance(levelRing);
        LevelRun lr = g.levelRun;
        if (lr != null)
            for (int i = 0; i < lr.heals.size + lr.relays.size; i++) ringInsts.add(new ModelInstance(levelRing));
    }

    /** Effects and messages for what the level reported this step. */
    void events(int ev) {
        if (ev == 0) return;
        LevelRun lr = g.levelRun;
        Level level = g.level;
        WindAudio wind = g.wind;
        if ((ev & LevelRun.EV_HEAL) != 0) {
            g.particles.pop(lr.eventAt, LevelRun.HEAL_RADIUS, HEAL.r, HEAL.g, HEAL.b);
            g.flash("Health +" + Math.round(level.healAmount));
        }
        if ((ev & LevelRun.EV_HEALTH_FULL) != 0) g.flash("Health full");
        if ((ev & LevelRun.EV_RELAY) != 0) {
            g.particles.pop(lr.eventAt, LevelRun.RELAY_RADIUS, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b);
            g.flash("Relay " + lr.relaysLit() + "/" + lr.relays.size + " awake");
            if (wind != null) wind.boom(0.25f);
        }
        if ((ev & LevelRun.EV_UNSEALED) != 0) {
            g.flash(level.relic == Level.Relic.RELAYS ? "Seal broken" : "Shield down");
            if (wind != null) wind.boom(0.5f);
        }
        if ((ev & LevelRun.EV_DESTROYED) != 0) {
            g.feel.add(MathUtils.clamp(0.45f - lr.core.dst(g.board.pos) / 1500f, 0.15f, 0.4f));
            if (wind != null) wind.boom(1f);
            g.flash(level.relic == Level.Relic.HEIST ? "Core destroyed: hunters incoming" : "Core destroyed");
        }
        if ((ev & LevelRun.EV_HOME_SHUT) != 0) g.flash("Beacon shut: hunters still flying");
        if ((ev & LevelRun.EV_COMPLETE) != 0) {
            g.saveLevel();
            introTime = 0f;
            g.hud.statusTime = 0f;   // the result card says it; a lap's message would only repeat it
            if (wind != null) wind.boom(0.4f);
        }
    }

    /** Healing and relay rings (facing the screen, as the gates do), the home beacon, and the relic. Inside modelBatch. */
    void render() {
        LevelRun lr = g.levelRun;
        Dogfight dogfight = g.dogfight;
        Theme theme = g.theme;
        ModelBatch modelBatch = g.modelBatch;
        float viewTime = g.viewTime;
        int k = 0;
        for (LevelRun.Ring r : lr.heals) {
            ModelInstance inst = ringInsts.get(k++);
            ringColour(inst, r.taken ? SPENT : HEAL, r.taken ? 0f : 0.55f);
            g.rings.billboard(inst, r.centre);
            inst.transform.scale(r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER);
            modelBatch.render(inst, g.env);
        }
        for (LevelRun.Ring r : lr.relays) {
            ModelInstance inst = ringInsts.get(k++);
            ringColour(inst, r.taken ? MENU_ACCENT : tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f),
                    r.taken ? 0.8f : 0.15f);
            if (!r.taken) ((ColorAttribute) inst.materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.25f);
            g.rings.billboard(inst, r.centre);
            inst.transform.scale(r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER);
            modelBatch.render(inst, g.env);
        }
        if (lr.home != null) {
            // The beacon is an objective, so it wears the objective's accent (the core's, the relays'),
            // never the healing rings' green; and it is a gyroscope like the core, not a flat ring:
            // two rings turn inside it, slowly while it is shut, fast once it lets the board in.
            boolean open = lr.homeOpen(dogfight);
            float pulse = 0.75f + 0.25f * MathUtils.sin(viewTime * 5f);
            Color dull = tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f);
            if (open) ringColour(homeInst, MENU_ACCENT, pulse);
            else {
                ringColour(homeInst, dull, 0f);
                ((ColorAttribute) homeInst.materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(lr.coreDown ? 0.3f : 0.12f);
            }
            g.rings.billboard(homeInst, lr.home.centre);
            float sc = lr.home.radius / SkyWorld.RING_OUTER;
            homeInst.transform.scale(sc, sc, sc);
            modelBatch.render(homeInst, g.env);
            for (int i = 0; i < homeGyro.length; i++) {
                float gs = sc * (i == 0 ? 0.68f : 0.5f), spin = (open ? 90f : 20f) * (i == 0 ? 1f : -1.4f);
                homeGyro[i].transform.setToTranslation(lr.home.centre).rotate(lr.home.up, viewTime * spin)
                        .rotate(Vector3.X, 90f + i * 70f + viewTime * spin * 0.6f).scale(gs, gs, gs);
                if (open) ringColour(homeGyro[i], MENU_ACCENT, 0.6f * pulse);
                else {
                    ringColour(homeGyro[i], dull, 0f);
                    ((ColorAttribute) homeGyro[i].materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.1f);
                }
                modelBatch.render(homeGyro[i], g.env);
            }
            // Nearly opaque when open: a thin gold over blue sky reads green, the healing rings' colour.
            if (lr.coreDown && !lr.complete) beam(lr.home.centre, lr.home.up, lr.home.radius, MENU_ACCENT, open ? 9f : 4f, open ? 0.85f : 0.25f);
        }
        if (!lr.hasCore || lr.coreDown) return;
        boolean sealed = lr.sealed(dogfight);
        // Its column of light: thin and faint while sealed, bright once it can be shot.
        beam(lr.core, lr.coreUp, 9f, MENU_ACCENT, sealed ? 4f : 7f, sealed ? 0.3f : 0.5f);   // ~3 px wide at 2 km
        // The core: a glowing sphere in a turning gyroscope, white for a moment when a round lands.
        Vector3 at = sp.set(lr.core);
        float pulse = 0.75f + 0.25f * MathUtils.sin(viewTime * 3f);
        coreInst.transform.setToTranslationAndScaling(at, tmpV.set(4.5f, 4.5f, 4.5f));
        boolean hit = dogfight != null && dogfight.core != null && dogfight.core.hitFlash > 0f;
        ringColour(coreInst, hit ? Color.WHITE : MENU_ACCENT, hit ? 1f : pulse);
        modelBatch.render(coreInst, g.env);
        for (int i = 0; i < gyro.length; i++) {
            // The gyroscope's rings, inside the 12 m shield: 9.5 m and, the designer's (2026-12-08), 6.1 m.
            float sc = i == 0 ? 0.8f : 0.511f;
            gyro[i].transform.setToTranslation(at).rotate(lr.coreUp, viewTime * (i == 0 ? 70f : -45f))
                    .rotate(Vector3.X, 90f + i * 60f + viewTime * (i == 0 ? 25f : 40f)).scale(sc, sc, sc);
            ringColour(gyro[i], tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f), 0f);
            ((ColorAttribute) gyro[i].materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.35f);
            modelBatch.render(gyro[i], g.env);
        }
        if (sealed) {   // the shield: toon cells, clear in the middle, emerald and solid at the edge (their tint)
            shieldInst.transform.setToTranslationAndScaling(lr.core, tmpV.set(1f, 1f, 1f).scl(LevelRun.SHIELD_RADIUS));
            ringColour(shieldInst, Color.WHITE, 0f);
            ((ColorAttribute) shieldInst.materials.get(0).get(ColorAttribute.Emissive)).color.set(SHIELD_GLOW);
            ((BlendingAttribute) shieldInst.materials.get(0).get(BlendingAttribute.Type)).opacity = 0.62f + 0.08f * MathUtils.sin(viewTime * 2f);
            modelBatch.render(shieldInst, g.env);
        }
    }

    /** A translucent column of light `width` wide, from `from` (plus `lift` along up) 400 m up. */
    private void beam(Vector3 from, Vector3 up, float lift, Color c, float width, float opacity) {
        hf.set(Math.abs(up.x) < 0.9f ? 1f : 0f, Math.abs(up.x) < 0.9f ? 0f : 1f, 0f);
        bx.set(hf).crs(up).nor();
        bz.set(bx).crs(up).nor();
        float len = 400f;
        Basis.set(beamInst.transform, bx, up, bz, tmpV.set(from).mulAdd(up, lift + len / 2f)).scale(width, len, width);
        ringColour(beamInst, c, 1f);
        ((BlendingAttribute) beamInst.materials.get(0).get(BlendingAttribute.Type)).opacity = opacity;
        g.modelBatch.render(beamInst, g.env);
    }

    /** Set an instance's first material to colour c, glowing at `glow` of it. */
    private static void ringColour(ModelInstance inst, Color c, float glow) {
        Material m = inst.materials.get(0);
        ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(c);
        ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(c).mul(glow);
    }

    /** Halos: lit healing rings, the core, and the open beacon (between billboards.begin and end). */
    void glows(Billboards billboards) {
        LevelRun lr = g.levelRun;
        Dogfight dogfight = g.dogfight;
        float pulse = 0.5f + 0.5f * MathUtils.sin(g.viewTime * 4f);
        for (LevelRun.Ring r : lr.heals)
            if (!r.taken) billboards.glow(r.centre, r.radius * 2.4f, HEAL.r, HEAL.g, HEAL.b, 0.07f + 0.04f * pulse);
        if (lr.hasCore && !lr.coreDown)
            billboards.glow(lr.core, lr.sealed(dogfight) ? 40f : 60f, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b, 0.2f + 0.1f * pulse);
        if (lr.home != null && lr.coreDown)
            billboards.glow(lr.home.centre, lr.home.radius * (lr.homeOpen(dogfight) ? 3.2f : 2f), MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b,
                    lr.homeOpen(dogfight) ? 0.2f + 0.1f * pulse : 0.06f);
    }

    /**
     * Where to go: dark relays and the core (pinned to the screen edge), the beacon while the core
     * is down, and healing rings once the board is hurt (pinned only when it is low).
     */
    void drawMarkers() {
        LevelRun lr = g.levelRun;
        if (lr.complete) return;
        Dogfight dogfight = g.dogfight;
        Tunables tunables = g.tunables;
        Overlay o = g.overlay;
        ShapeRenderer shapes = o.shapes;
        PerspectiveCamera cam = g.chase.cam;
        int w = Gdx.graphics.getWidth();
        shapes.setProjectionMatrix(o.screen());
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (dogfight != null && !dogfight.dead && dogfight.hp < tunables.playerHp) {
            boolean low = dogfight.hp < tunables.playerHp * 0.5f;
            for (LevelRun.Ring r : lr.heals) if (!r.taken) o.marker(r.centre, HEAL, 5f, 9f, low);
        }
        for (LevelRun.Ring r : lr.relays) if (!r.taken) o.marker(r.centre, MENU_ACCENT, 6f, 10f, true);
        // The core's marker leaves it once it is near and in view: the core and its beam show themselves.
        if (lr.hasCore && !lr.coreDown && !(lr.core.dst(g.board.pos) < 900f && o.inView(lr.core))) {
            boolean sealed = lr.sealed(dogfight);
            o.marker(lr.core, sealed ? HUD_MUTED : MENU_ACCENT, sealed ? 5f : 8f, sealed ? 9f : 13f, true);
        }
        homeMarked = false;
        if (lr.home != null && lr.coreDown) {   // a ringed marker, labelled in the text pass (drawText)
            boolean open = lr.homeOpen(dogfight);
            homeBeside = open && o.inView(lr.home.centre);
            if (homeBeside) {   // in view the beacon shows itself; only its label, beside its right edge (the rider sits in front of it)
                homeRight.set(cam.direction).crs(cam.up).nor();
                cam.project(marker.set(lr.home.centre).mulAdd(homeRight, lr.home.radius + 4f));
                o.markX = Math.max(marker.x, w / 2f + 40f);
                o.markY = marker.y;
            } else if (open) {
                o.marker(lr.home.centre, MENU_ACCENT, 13f, 17f, true);
                shapes.setColor(Color.BLACK);
                shapes.circle(o.markX, o.markY, 10f);
                shapes.setColor(MENU_ACCENT);
                shapes.circle(o.markX, o.markY, 7.5f);
                shapes.setColor(Color.BLACK);
                shapes.circle(o.markX, o.markY, 3f);
            } else o.marker(lr.home.centre, HUD_MUTED, 6f, 9f, true);
            homeMarkX = o.markX;
            homeMarkY = o.markY;
            homeMarked = open;
        }
        shapes.end();
    }

    /** What the level asks now, in one line under its panel. */
    String objective() {
        LevelRun lr = g.levelRun;
        Level level = g.level;
        Dogfight dogfight = g.dogfight;
        String o;
        switch (level.relic) {
            case RELAYS: o = lr.sealed(dogfight) ? "Fly through every relay" : "Destroy the core" + coreLeft(); break;
            case GUARDED: o = lr.sealed(dogfight) ? "Down every turret" : "Destroy the core" + coreLeft(); break;
            case HEIST:
                o = !lr.coreDown ? "Destroy the core" + coreLeft()
                        : lr.homeOpen(dogfight) ? "Fly home through the beacon" /* its marker gives the distance */ : "Shoot down the hunters, then fly home";
                break;
            default:
                o = level.kind == Level.Kind.RACE ? "" : dogfight != null && dogfight.turretCount() > 0 ? "Down every turret"
                        : dogfight != null && dogfight.balloonCount() > 0 ? "Pop every balloon" : "Shoot down every pursuer";
                break;
        }
        return o;
    }

    /** ": 64% left" once the core has taken a round, else "". */
    private String coreLeft() {
        Dogfight.Target c = g.dogfight != null ? g.dogfight.core : null;
        if (c == null || c.hp >= g.tunables.coreHp) return "";
        return ": " + Math.max(1, Math.round(100f * c.hp / g.tunables.coreHp)) + "% left";
    }

    /** "640 m" or "1.4 km" from the board. */
    private String distance(Vector3 p) {
        float d = p.dst(g.board.pos);
        return d < 1000f ? Math.round(d / 10f) * 10 + " m" : String.format(java.util.Locale.ROOT, "%.1f km", d / 1000f);
    }

    /** The beacon's label, the level's name, the intro card while it is new, and the result card once it is complete (the HUD's text pass). */
    void drawText(int w, int h, float k, float m, float delta) {
        LevelRun lr = g.levelRun;
        Level level = g.level;
        SpriteBatch batch = g.overlay.batch;
        Fonts fonts = g.overlay.fonts;
        if (homeMarked && !lr.complete) {   // the open beacon's marker says what it is
            String label = "Home  " + distance(lr.home.centre);
            if (homeBeside) fonts.draw(batch, fonts.ui, label, homeMarkX + 8f * k, homeMarkY + 7f * k, 16f * k, MENU_ACCENT, Align.left);
            else {
                boolean below = homeMarkY > h - 60f * k;   // under a marker pinned to the top edge, else above
                float ly = below ? homeMarkY - 24f * k : homeMarkY + 28f * k;
                float lx = MathUtils.clamp(homeMarkX, 60f * k, w - 60f * k);
                fonts.draw(batch, fonts.ui, label, lx, ly, 16f * k, MENU_ACCENT, Align.center);
            }
        }
        float lw = fonts.draw(batch, fonts.ui, "Level " + level.number + " of " + Level.ALL.length, m, h - m, 15f * k, HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.ui, level.name, m + lw + 10f * k, h - m, 15f * k, HUD_TEXT, Align.left);
        introTime = Math.max(0f, introTime - delta);
        float cy = h * 0.70f;
        if (lr.complete) {
            boolean last = level.number == Level.ALL.length;
            fonts.draw(batch, fonts.display, last ? "Campaign complete" : "Level complete", w / 2f, cy + 40f * k, 40f * k, HUD_GOOD, Align.center);
            float par = g.levelPar;
            String time = (level.kind == Level.Kind.RACE ? "Lap " : "Time ") + HudView.clock(lr.result)
                    + (par > 0f ? "     Par " + HudView.clock(par) + (lr.result <= par ? ", beaten" : "") : "")
                    + "     Best " + HudView.clock(g.levelBest[level.number - 1]);
            fonts.draw(batch, fonts.ui, time, w / 2f, cy - 6f * k, 20f * k, HUD_TEXT, Align.center);
            fonts.draw(batch, fonts.ui, (last ? "Enter  Campaign" : "Enter  Next: " + Level.ALL[level.number].name)
                    + "        R  Fly it again        Esc  Menu", w / 2f, cy - 38f * k, 17f * k, HUD_MUTED, Align.center);
        } else if (introTime > 0f) {
            float a = MathUtils.clamp(introTime / 1f, 0f, 1f);
            fonts.draw(batch, fonts.display, level.name, w / 2f, cy + 30f * k, 40f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
            fonts.draw(batch, fonts.ui, level.intro, w / 2f, cy - 14f * k, 19f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
        }
    }

    @Override public void dispose() {
        for (Model m : models) m.dispose();
        for (Model m : ringModels) m.dispose();
    }
}
