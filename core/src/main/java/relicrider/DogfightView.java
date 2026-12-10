package relicrider;

import static relicrider.Palette.*;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.BoxShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.SphereShapeBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * The dogfight as drawn and heard (dogfight-brief.md): turrets with their barrels, balloons and the hunters, rounds
 * and shells as streaks with halos, what each of the fight's events looks and sounds like, and its overlay (target
 * markers, the pipper, the lock brackets, the hit arrow and the red edge). Reads the game's state; owns its models.
 */
final class DogfightView implements Disposable {
    private static final Color TURRET = new Color(0.55f, 0.14f, 0.1f, 1f), TURRET_DEAD = new Color(0.08f, 0.08f, 0.08f, 1f),
            HUNTER = new Color(0.16f, 0.16f, 0.18f, 1f), HUNTER_GLOW = new Color(0.95f, 0.12f, 0.15f, 1f),
            BALLOON = new Color(1f, 0.2f, 0.13f, 1f), WARN = new Color(1f, 0.45f, 0.05f, 1f),
            TRACER = new Color(1f, 0.7f, 0.05f, 1f), SHELL = new Color(1f, 0.3f, 0.15f, 1f),
            FIRE = new Color(1f, 0.6f, 0.15f, 1f), MARK = new Color(0.9f, 0.15f, 0.1f, 1f),
            ENEMY_TRACER = new Color(1f, 0.2f, 0.35f, 1f), ENEMY_MARK = new Color(1f, 0.25f, 0.6f, 1f);
    private static final Color HURT_OUT = new Color(0.8f, 0f, 0f, 0f);
    private final RelicRiderGame g;
    private final Array<Model> models = new Array<>();
    private final Model tracerModel, turretModel, barrelModel, balloonModel, hunterModel;
    /** Turrets (with their barrels), balloons and hunters drawn this frame, pooled by kind: the endless run adds and drops targets as it goes. */
    private final Array<ModelInstance> targetInsts = new Array<>(), barrelInsts = new Array<>(), balloonInsts = new Array<>(),
            enemyInsts = new Array<>();
    private final Array<ModelInstance> fxDraw = new Array<>(), fxPool = new Array<>();
    private final Quaternion enemyRot = new Quaternion();
    /** The red edge's strength (s left of 0.35) and the seconds since the last hit (its arrow fades over 1.2 s). */
    float hurtFlash;
    private float hurtAge = 99f;
    private final Vector3 hurtFrom = new Vector3(), pip = new Vector3(), marker = new Vector3();
    private final Color hurtIn = new Color();
    private final Vector3 tmpV = new Vector3(), up = new Vector3(), sp = new Vector3(), hf = new Vector3(), sx = new Vector3(), sz = new Vector3(), by = new Vector3();

    /** `art`: the art pass's props replace the plain shapes (false with -Pkit=false). */
    DogfightView(RelicRiderGame g, boolean art) {
        this.g = g;
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        // Pursuers: a dark faceted hunter with a red halo and eye, not a surfer.
        hunterModel = Meshes.hunter(mb, pn, new Material(ColorAttribute.createDiffuse(HUNTER), ColorAttribute.createEmissive(Color.BLACK)),
                new Material(ColorAttribute.createDiffuse(HUNTER_GLOW), ColorAttribute.createEmissive(HUNTER_GLOW)));
        models.add(hunterModel);
        // A unit sphere (balloons without the props), a unit box (tracers), a turret and its barrel.
        Model sphereModel = Meshes.glowSphere(mb, pn);
        models.add(sphereModel);
        tracerModel = mb.createBox(1f, 1f, 1f, new Material(ColorAttribute.createDiffuse(TRACER),
                ColorAttribute.createEmissive(TRACER)), pn);
        models.add(tracerModel);
        mb.begin();
        MeshPartBuilder tb = mb.part("turret", GL20.GL_TRIANGLES, pn, new Material(ColorAttribute.createDiffuse(TURRET),
                ColorAttribute.createEmissive(Color.BLACK)));
        BoxShapeBuilder.build(tb, 0, -1f, 0, 7f, 3f, 7f);        // squat base on the pillar top (top at -2.5 m)
        SphereShapeBuilder.build(tb, 4.4f, 3.6f, 4.4f, 12, 8);   // dome
        Model turret = mb.end();
        models.add(turret);
        Model barrel = mb.createBox(0.7f, 0.7f, 6f, new Material(ColorAttribute.createDiffuse(TURRET),
                ColorAttribute.createEmissive(Color.BLACK)), pn);
        models.add(barrel);
        // The art pass's props (art/props/build.py), each standing in for the shape above at its size;
        // without the kits (-Pkit=false) the plain shapes stay.
        turretModel = Props.load("turret", turret, art, models);
        barrelModel = Props.load("barrel", barrel, art, models);
        balloonModel = Props.load("balloon", sphereModel, art, models);
    }

    /** Forget the pooled turrets and balloons (a new world). */
    void clearPools() {
        targetInsts.clear();
        barrelInsts.clear();
        balloonInsts.clear();
    }

    /** The target an EV_DOWN event is about (it has just died where the event happened), or null. */
    private Dogfight.Target downed(Vector3 at) {
        Dogfight dogfight = g.dogfight;
        for (int ti = 0; ti < dogfight.targets.size; ti++) { Dogfight.Target t = dogfight.targets.get(ti); if (!t.alive && t.pos.dst2(at) < 1e-4f) return t; }
        return null;
    }

    /** Sounds and effects for what the dogfight reported since the last frame. */
    void events() {
        Dogfight dogfight = g.dogfight;
        FlightModel board = g.board;
        Particles particles = g.particles;
        WindAudio wind = g.wind;
        for (Dogfight.Event e : dogfight.events) {
            float dist = e.pos.dst(board.pos);
            switch (e.type) {
                case Dogfight.EV_FIRE:
                    if (wind != null) wind.fire();
                    particles.muzzle(e.pos, board.vel, TRACER.r, TRACER.g, TRACER.b, 0.9f);
                    break;
                case Dogfight.EV_HIT:
                    particles.sparks(e.pos);
                    break;
                case Dogfight.EV_DOWN: {
                    Dogfight.Target t = downed(e.pos);
                    if (t != null && t.kind == Dogfight.CORE) {   // the level's EV_DESTROYED adds the rest
                        particles.explosion(e.pos, tmpV.setZero(), 1.8f);
                        particles.pop(e.pos, LevelRun.SHIELD_RADIUS, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b);
                        break;
                    }
                    if (t != null && t.kind == Dogfight.BALLOON) particles.pop(e.pos, t.radius / Dogfight.BALLOON_REACH, BALLOON.r, BALLOON.g, BALLOON.b);
                    else particles.explosion(e.pos, t != null && t.kind == Dogfight.PURSUER ? tmpV.set(t.body.body.vel).scl(0.3f)
                            : tmpV.setZero(), t != null && t.kind == Dogfight.PURSUER ? 0.8f : 1f);
                    if (dist < 400f) g.feel.add(0.2f * (1f - dist / 400f));
                    if (wind != null) wind.boom(MathUtils.clamp(1.2f - dist / 900f, 0.25f, 1f));
                    String what = t != null && t.kind == Dogfight.PURSUER ? "Pursuer down" : t != null && t.kind == Dogfight.BALLOON ? "Balloon down"
                            : t != null && t.kind == Dogfight.TURRET && g.endless != null ? "Turret down" : "Target down";
                    g.flash(g.endless != null ? what + "  " + HudView.combo(g.endless.combo) : what);   // the combo it raised (Endless steps before the view takes events)
                    break;
                }
                case Dogfight.EV_SHIELD: {   // rounds on the sealed core: sparks on the shell, and why
                    particles.sparks(e.pos);
                    g.flash(g.level != null && g.level.relic == Level.Relic.RELAYS ? "Sealed: wake the relays" : "Shielded: down the turrets");
                    break;
                }
                case Dogfight.EV_BURST:
                    particles.flak(e.pos, g.tunables.flakBlastRadius);
                    if (wind != null && dist < 500f) wind.boom(0.6f * (1f - dist / 500f));
                    break;
                case Dogfight.EV_PLAYER_HIT:
                    // A burst's shells land within ~0.5 s: shake and flash once per burst, not per
                    // shell (game-feel budget: no more than ~2 flashes a second).
                    if (hurtAge >= 0.5f) {
                        g.feel.add(0.55f);
                        hurtFlash = 0.35f;
                    }
                    hurtAge = 0f;
                    hurtFrom.set(e.dir);
                    break;
                case Dogfight.EV_PLAYER_DOWN:
                    particles.explosion(e.pos, tmpV.set(board.vel).scl(0.3f), 1.1f);
                    g.feel.add(1f);
                    if (wind != null) wind.boom(1f);
                    g.flash(g.hud.downWhy(true));   // the panel says what restarts
                    break;
                case Dogfight.EV_STOP:
                    if (dist < 1500f) particles.dust(tmpV.set(e.pos).mulAdd(board.planet.upAt(e.pos, up), 1.5f), 2.5f);
                    break;
                case Dogfight.EV_ENEMY_FIRE:
                    if (dist < 1500f) particles.muzzle(e.pos, tmpV.setZero(), ENEMY_TRACER.r, ENEMY_TRACER.g, ENEMY_TRACER.b, 2f);
                    if (wind != null && dist < 900f) wind.enemyShot(0.8f * (1f - dist / 900f));
                    break;
                case Dogfight.EV_WAVE:
                    g.flash("Wave " + dogfight.wave);
                    break;
                case Dogfight.EV_FLAK_FIRE:
                    particles.muzzle(e.pos, tmpV.setZero(), FIRE.r, FIRE.g, FIRE.b, 3f);
                    break;
                case Dogfight.EV_CLEARED:
                    if (g.level != null) {   // the level says what clearing means
                        if (g.level.relic == Level.Relic.HEIST) g.flash("Hunters down: beacon open");
                        break;
                    }
                    g.flash("Cleared in " + HudView.clock(dogfight.lastTime) + (dogfight.best == dogfight.lastTime ? "  -  best" : ""));
                    break;
                default:
                    break;
            }
        }
        dogfight.clearEvents();
    }

    /** Targets, rounds and shells. Inside modelBatch.begin/end; `alpha` places the hunters between their last two steps. */
    void render(float alpha) {
        Dogfight dogfight = g.dogfight;
        ModelBatch modelBatch = g.modelBatch;
        PerspectiveCamera cam = g.chase.cam;
        int enemies = 0, turrets = 0, balloons = 0;
        for (int i = 0; i < dogfight.targets.size; i++) {
            Dogfight.Target t = dogfight.targets.get(i);
            if (t.kind == Dogfight.PURSUER) {   // added per wave, after the fixed targets
                if (!t.alive) continue;
                while (enemyInsts.size <= enemies) enemyInsts.add(new ModelInstance(hunterModel));
                ModelInstance e = enemyInsts.get(enemies++);
                enemyRot.set(t.body.body.rot);
                // Drawn at its true size (15 m, inside its 18 m hitbox): ~15 px at 400 m.
                e.transform.set(sp.set(t.prevPos).lerp(t.pos, alpha), enemyRot);
                boolean hit = t.hitFlash > 0f;
                ((ColorAttribute) e.materials.get(0).get(ColorAttribute.Emissive)).color.set(hit ? Color.WHITE : Color.BLACK);
                ((ColorAttribute) e.materials.get(1).get(ColorAttribute.Emissive)).color.set(hit ? Color.WHITE : HUNTER_GLOW);
                modelBatch.render(e, g.env);
                continue;
            }
            if (t.kind == Dogfight.CORE) continue;   // drawn with its level (LevelView)
            if (t.kind == Dogfight.BALLOON && !t.alive) continue;
            ModelInstance inst, barrel = null;
            if (t.kind == Dogfight.BALLOON) {
                while (balloonInsts.size <= balloons) balloonInsts.add(new ModelInstance(balloonModel));
                inst = balloonInsts.get(balloons++);
            } else {
                while (targetInsts.size <= turrets) { targetInsts.add(new ModelInstance(turretModel)); barrelInsts.add(new ModelInstance(barrelModel)); }
                inst = targetInsts.get(turrets);
                barrel = barrelInsts.get(turrets++);
            }
            Material mat = inst.materials.get(0);
            Color diffuse = ((ColorAttribute) mat.get(ColorAttribute.Diffuse)).color;
            Color body = ((ColorAttribute) mat.get(ColorAttribute.Emissive)).color.set(Color.BLACK);
            // The warning lights the turret's vents (their own material), or all of it on the plain shape.
            Material vents = inst.getMaterial("turretGlow");
            Color glow = vents != null ? ((ColorAttribute) vents.get(ColorAttribute.Emissive)).color.set(Color.BLACK) : body;
            if (t.kind == Dogfight.BALLOON) {
                if (!t.alive) continue;
                float drawn = t.radius / Dogfight.BALLOON_REACH;   // the hit sphere reaches the gem's tip
                inst.transform.setToTranslationAndScaling(t.pos, tmpV.set(drawn, drawn, drawn));
                diffuse.set(BALLOON);
                Material line = inst.getMaterial("balloonLine");   // its toon outline: a darker red, not black
                if (line != null) ((ColorAttribute) line.get(ColorAttribute.Emissive)).color.set(BALLOON).mul(0.4f);
            } else {
                // Upright on the pillar top; the barrel points where the turret is aiming.
                hf.set(1, 0, 0);
                if (Math.abs(hf.dot(t.up)) > 0.9f) hf.set(0, 0, 1);
                sx.set(t.up).crs(hf).nor();
                sz.set(sx).crs(t.up).nor();
                Basis.set(inst.transform, sx, t.up, sz, t.pos);
                diffuse.set(t.alive ? TURRET : TURRET_DEAD);
                if (t.alive && t.state == Dogfight.WARN)   // the telegraph: ramps up over the glow
                    glow.set(WARN).mul(Math.max(vents != null ? 0.22f : 0f, 1f - t.timer / Math.max(0.01f, g.tunables.flakWarn)));
                else if (t.alive && t.state == Dogfight.BURST) glow.set(WARN);
                else if (t.alive && vents != null) glow.set(WARN).mul(0.22f);   // idle: the vents smoulder (the designer's pick)
            }
            if (t.hitFlash > 0f) { glow.set(Color.WHITE); body.set(Color.WHITE); }
            modelBatch.render(inst, g.env);
            if (barrel != null && t.alive) {
                Material bm = barrel.materials.get(0), bore = barrel.getMaterial("turretGlow");
                ((ColorAttribute) bm.get(ColorAttribute.Diffuse)).color.set(TURRET);
                ((ColorAttribute) bm.get(ColorAttribute.Emissive)).color.set(bore != null ? body : glow);
                if (bore != null) ((ColorAttribute) bore.get(ColorAttribute.Emissive)).color.set(glow);
                sz.set(t.aim).scl(-1f);   // the barrel box runs along z; its -z end points out
                hf.set(Math.abs(sz.dot(t.up)) > 0.95f ? sx : t.up);
                sx.set(hf).crs(sz).nor();
                by.set(sz).crs(sx).nor();
                sp.set(t.pos).mulAdd(t.up, 1.5f).mulAdd(t.aim, 3.5f);
                Basis.set(barrel.transform, sx, by, sz, sp);
                modelBatch.render(barrel, g.env);
            }
        }

        // Rounds and shells as streaks along their flight, wider with distance so they stay visible.
        fxDraw.clear();
        int used = 0;
        for (Rounds.Round r : dogfight.rounds.live) {
            ModelInstance inst = pooled(used++, tracerModel);
            boolean flak = r.kind == Rounds.FLAK, enemy = r.kind == Rounds.ENEMY;
            // 30 m: a round covers ~17 m a frame at 60 fps, so the streaks join up into a line.
            // The tail stops at the gun (player rounds: the board's position now, not where it fired
            // from, which the camera has flown into a few frames later).
            sz.set(r.vel).nor().scl(-1f);
            float len = Math.min(flak ? 10f : 30f, flak || enemy ? r.pos.dst(r.origin) : -tmpV.set(r.pos).sub(g.board.pos).dot(sz));
            if (len < 0.5f) { used--; continue; }
            hf.set(Math.abs(sz.y) > 0.9f ? 1f : 0f, Math.abs(sz.y) > 0.9f ? 0f : 1f, 0f);
            sx.set(hf).crs(sz).nor();
            by.set(sz).crs(sx).nor();
            sp.set(r.pos).mulAdd(sz, len / 2f);
            float wdt = Math.max(0.03f, sp.dst(cam.position) * (flak ? 0.007f : 0.005f));   // ~2.5 px at 720p, near or far
            Basis.set(inst.transform, sx, by, sz, sp).scale(wdt, wdt, len);
            Material m = inst.materials.get(0);
            Color c = flak ? SHELL : enemy ? ENEMY_TRACER : TRACER;
            ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(c);
            ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(c);
            fxDraw.add(inst);
        }
        modelBatch.render(fxDraw, g.env);
    }

    /** The i-th pooled instance, re-made if it was last used for another model. */
    private ModelInstance pooled(int i, Model model) {
        while (fxPool.size <= i) fxPool.add(new ModelInstance(model));
        ModelInstance inst = fxPool.get(i);
        if (inst.model != model) fxPool.set(i, inst = new ModelInstance(model));
        if (inst.materials.get(0).get(BlendingAttribute.Type) != null)
            ((BlendingAttribute) inst.materials.get(0).get(BlendingAttribute.Type)).opacity = 1f;
        return inst;
    }

    /** Halos on rounds and shells (between billboards.begin and end). */
    void glows(Billboards billboards) {
        for (Rounds.Round r : g.dogfight.rounds.live) {
            Color c = r.kind == Rounds.FLAK ? SHELL : r.kind == Rounds.ENEMY ? ENEMY_TRACER : TRACER;
            float size = Math.max(1.2f, r.pos.dst(g.chase.cam.position) * 0.012f);
            billboards.glow(r.pos, size, c.r, c.g, c.b, 0.55f);
        }
    }

    /** Pipper, turret markers, the hit arrow and the red edge. */
    void drawOverlay(float delta) {
        Dogfight dogfight = g.dogfight;
        Overlay o = g.overlay;
        ShapeRenderer shapes = o.shapes;
        PerspectiveCamera cam = g.chase.cam;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        hurtAge += delta;
        hurtFlash = Math.max(0f, hurtFlash - delta);
        shapes.setProjectionMatrix(o.screen());
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        // Live turrets: dark red dots, orange and bigger while one is about to fire.
        for (int ti = 0; ti < dogfight.targets.size; ti++) {
            Dogfight.Target t = dogfight.targets.get(ti);
            if (!t.alive || t.kind != Dogfight.TURRET) continue;
            boolean firing = t.state == Dogfight.WARN || t.state == Dogfight.BURST;
            o.marker(t.pos, firing ? WARN : MARK, firing ? 7f : 5f, firing ? 12f : 9f);
        }
        // Pursuers: pink dots, pinned to the screen edge when off screen or behind.
        for (int ti = 0; ti < dogfight.targets.size; ti++) { Dogfight.Target t = dogfight.targets.get(ti); if (t.alive && t.kind == Dogfight.PURSUER) o.marker(t.pos, ENEMY_MARK, 5f, 10f); }
        // Where the rounds meet a locked pursuer: put the pipper on this diamond.
        if (!dogfight.dead && dogfight.locked != null && dogfight.locked.kind == Dogfight.PURSUER && dogfight.haveLead
                && marker.set(dogfight.lead).sub(cam.position).dot(cam.direction) > 0) {
            cam.project(marker.set(dogfight.lead));
            for (int k = 0; k < 2; k++) {
                float r = k == 0 ? 8f : 6f;
                shapes.setColor(k == 0 ? Color.BLACK : MENU_ACCENT);
                shapes.triangle(marker.x - r, marker.y, marker.x + r, marker.y, marker.x, marker.y + r);
                shapes.triangle(marker.x - r, marker.y, marker.x + r, marker.y, marker.x, marker.y - r);
            }
        }
        // Where the last hit came from: a red wedge around the centre, fading over a second.
        if (hurtAge < 1.2f && !dogfight.dead) {
            float a = 1f - hurtAge / 1.2f;
            tmpV.set(hurtFrom);
            float sxv = tmpV.dot(sx.set(cam.direction).crs(cam.up).nor());
            float syv = tmpV.dot(cam.up);
            float ang = MathUtils.atan2(syv, sxv);
            float cx = w / 2f, cy = h / 2f, r0 = Math.min(w, h) * 0.16f;
            shapes.setColor(0.9f, 0.1f, 0.05f, 0.85f * a);
            float spread = 0.22f;
            shapes.triangle(cx + MathUtils.cos(ang) * (r0 + 26), cy + MathUtils.sin(ang) * (r0 + 26),
                    cx + MathUtils.cos(ang - spread) * r0, cy + MathUtils.sin(ang - spread) * r0,
                    cx + MathUtils.cos(ang + spread) * r0, cy + MathUtils.sin(ang + spread) * r0);
        }
        // Red edge when hit.
        if (hurtFlash > 0f) {
            float a = 0.45f * hurtFlash / 0.35f, e = Math.min(w, h) * 0.05f;
            Color in = hurtIn.set(0.8f, 0f, 0f, a), out = HURT_OUT;
            shapes.rect(0, 0, w, e, in, in, out, out);
            shapes.rect(0, h - e, w, e, out, out, in, in);
            shapes.rect(0, 0, e, h, in, out, out, in);
            shapes.rect(w - e, 0, e, h, out, in, in, out);
        }
        shapes.end();

        // The pipper: where the rounds will be at the nearest target ahead's range (or 400 m).
        if (!dogfight.dead) {
            // Ranged on the locked target (or 400 m). Green when the rounds will hit it: inside the
            // hitbox, or with the nose inside the assist cone, which sends them straight at it.
            Dogfight.Target aimed = dogfight.locked;
            float range = aimed != null ? aimed.pos.dst(g.board.pos) : 400f;
            Dogfight.pipper(g.board, g.tunables, range, pip);
            boolean onTarget = false;
            if (aimed != null) {
                float off = dogfight.lockedOffDeg(g.board, g.tunables);
                Vector3 meet = aimed.kind == Dogfight.PURSUER && dogfight.haveLead ? dogfight.lead : aimed.pos;
                onTarget = pip.dst(meet) <= aimed.radius || (off >= 0f && off <= g.tunables.gunAssistDeg);
                drawLockBracket(aimed, onTarget);
            }
            boolean behind = hf.set(pip).sub(cam.position).dot(cam.direction) < 0;
            if (!behind) {
                cam.project(marker.set(pip));
                shapes.begin(ShapeRenderer.ShapeType.Line);
                Color c = dogfight.gun.overheated() ? WARN : onTarget ? GATE_NEXT : Color.WHITE;
                for (int k = 0; k < 2; k++) {   // a dark ring under a bright one reads on sky and ground
                    shapes.setColor(k == 0 ? Color.BLACK : c);
                    float rr = k == 0 ? 13f : 12f;
                    shapes.circle(marker.x, marker.y, rr, 24);
                    shapes.line(marker.x - rr - 6, marker.y, marker.x - rr + 3, marker.y);
                    shapes.line(marker.x + rr - 3, marker.y, marker.x + rr + 6, marker.y);
                    shapes.line(marker.x, marker.y + rr - 3, marker.x, marker.y + rr + 6);
                }
                shapes.end();
                shapes.begin(ShapeRenderer.ShapeType.Filled);
                shapes.setColor(c);
                shapes.circle(marker.x, marker.y, 2f);
                shapes.end();
            }
        }
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** Corner brackets round the locked target, sized to its hitbox on screen (at least 18 px). */
    private void drawLockBracket(Dogfight.Target t, boolean onTarget) {
        ShapeRenderer shapes = g.overlay.shapes;
        PerspectiveCamera cam = g.chase.cam;
        if (marker.set(t.pos).sub(cam.position).dot(cam.direction) <= 0) return;
        cam.project(marker.set(t.pos));
        float x = marker.x, y = marker.y;
        cam.project(marker.set(t.pos).mulAdd(cam.up, t.radius));
        float r = Math.max(18f, Math.abs(marker.y - y) * 1.4f), l = r * 0.45f;
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int k = 0; k < 2; k++) {   // dark under bright, so it reads on sky and ground
            shapes.setColor(k == 0 ? Color.BLACK : onTarget ? GATE_NEXT : MENU_ACCENT);
            float wdt = k == 0 ? 4f : 2f;
            for (int sxs = -1; sxs <= 1; sxs += 2) for (int sys = -1; sys <= 1; sys += 2) {
                float cx = x + sxs * r, cy = y + sys * r;
                shapes.rectLine(cx, cy, cx - sxs * l, cy, wdt);
                shapes.rectLine(cx, cy, cx, cy - sys * l, wdt);
            }
        }
        shapes.end();
    }

    @Override public void dispose() {
        for (Model m : models) m.dispose();
    }
}
