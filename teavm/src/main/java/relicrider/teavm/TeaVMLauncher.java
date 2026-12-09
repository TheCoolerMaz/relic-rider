package relicrider.teavm;

import com.github.xpenatan.gdx.teavm.backends.web.WebApplication;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplicationConfiguration;
import com.github.xpenatan.gdx.teavm.backends.web.assetloader.AssetInstance;
import com.github.xpenatan.gdx.teavm.backends.web.assetloader.AssetLoaderListener;
import com.github.xpenatan.gdx.teavm.backends.web.assetloader.AssetType;
import com.github.xpenatan.gdx.teavm.backends.web.assetloader.WebBlob;
import com.badlogic.gdx.Files;
import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Window;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.events.MouseEvent;
import relicrider.MotionAccumulator;
import relicrider.MouseMotion;
import relicrider.RelicRiderGame;
import relicrider.Soundtrack;

/** Browser entry point, compiled to JavaScript by gdx-teavm (see teavm/build.gradle). */
public class TeaVMLauncher {
    public static void main(String[] args) {
        // Capture flags from the page URL, as the desktop's -P flags: ?bench=20&moves=0-30:W&dogfight=false
        // sets relicrider.bench, relicrider.script (moves), relicrider.dogfight.
        String query = locationSearch();
        if (query.length() > 1) for (String kv : query.substring(1).split("&")) {
            int eq = kv.indexOf('=');
            if (eq <= 0) continue;
            String k = kv.substring(0, eq), v = decode(kv.substring(eq + 1));
            System.setProperty("relicrider." + ("moves".equals(k) ? "script" : k), v);
        }
        WebApplicationConfiguration config = new WebApplicationConfiguration("canvas");
        config.width = 0;    // 0 x 0 = fill the browser window, or itch's iframe
        config.height = 0;
        config.antialiasing = true;

        // gdx-teavm 1.6.2 keeps only the last pointer-locked mousemove of each frame (setDelta
        // stores, it does not add), so a 1000 Hz mouse lost most of its motion. Add up every
        // event's movement here instead.
        final MotionAccumulator motion = new MotionAccumulator();
        final int[] events = new int[1];
        Window.current().getDocument().addEventListener("mousemove", (EventListener<MouseEvent>) e -> {
            motion.movement(e.getMovementX(), e.getMovementY());
            events[0]++;
        });
        grabRawOnClick();
        MouseMotion mouse = new MouseMotion() {
            @Override public float takeX() { return motion.takeX(); }
            @Override public float takeY() { return motion.takeY(); }
            @Override public boolean isRaw() { return lockMode().startsWith("raw"); }
            @Override public boolean grabsOnClick() { return true; }
            @Override public String mode() { return "web pointer lock: " + lockMode(); }
            @Override public void toggleRaw() { toggleWantRaw(); }
            @Override public void allowGrab(boolean allowed) { setGrabAllowed(allowed); }
            @Override public boolean lockLostToEsc() { return lostToEsc(); }
            @Override public void report(String line) {
                sendReport("[RelicRider] " + line + ", mousemove events " + events[0]);
                events[0] = 0;
            }
        };
        RelicRiderGame game = new RelicRiderGame(mouse);
        game.musicFetch = TeaVMLauncher::fetchMusic;
        new WebApplication(game, config);
    }

    /**
     * The music (assets/music, ~15 MB) is left out of the preload (teavm/build.gradle), so the game
     * starts without waiting for it; a track is downloaded here the first time it is wanted, and
     * Gdx.files can read it once this calls back.
     */
    private static void fetchMusic(String path, Runnable ready) {
        AssetInstance.getLoaderInstance().loadAsset(path, AssetType.Binary, Files.FileType.Internal,
                new AssetLoaderListener<WebBlob>() {
                    @Override public void onSuccess(String url, WebBlob result) { ready.run(); }
                    @Override public void onFailure(String url) { System.out.println("[RelicRider] music not fetched: " + url); }
                });
    }

    @JSBody(script = "return window.location.search || '';")
    private static native String locationSearch();

    @JSBody(params = "s", script = "return decodeURIComponent(s);")
    private static native String decode(String s);

    /**
     * Pointer lock with unadjustedMovement (raw, unaccelerated motion), requested inside the click
     * itself so the browser counts it as a user gesture; the desktop build reads raw GLFW motion
     * to match. Falls back to plain pointer lock where the option is refused (Firefox, Safari).
     * F8 (toggleWantRaw) releases the lock; the next click re-grabs in the other mode, so the HUD
     * readout can compare raw and accelerated motion. window.relicriderLock says what was granted.
     */
    @JSBody(script = "var c = document.getElementById('canvas');"
            + "window.relicriderWantRaw = true; window.relicriderLock = 'none (click to grab)';"
            + "document.addEventListener('pointerlockchange', function () {"
            + "  if (document.pointerLockElement !== c) window.relicriderLock = 'none (click to grab)'; });"
            + "c.addEventListener('mousedown', function () {"
            + "  if (document.pointerLockElement === c || window.relicriderGrabOk === false) return;"
            + "  if (!window.relicriderWantRaw) {"
            + "    c.requestPointerLock(); window.relicriderLock = 'plain (browser motion)'; return; }"
            + "  var p;"
            + "  try { p = c.requestPointerLock({ unadjustedMovement: true }); } catch (e) { p = null; }"
            + "  if (p && p.then) {"
            + "    p.then(function () { window.relicriderLock = 'raw (unadjustedMovement granted)'; },"
            + "           function (e) { window.relicriderLock = 'plain (raw refused: ' + e.name + ')'; c.requestPointerLock(); });"
            + "  } else { window.relicriderLock = 'unknown (no promise; old browser)'; if (p === null) c.requestPointerLock(); }"
            + "});")
    private static native void grabRawOnClick();

    /** The game says each frame whether a click may grab (a click on a settings row keeps the cursor free). */
    @JSBody(params = "allowed", script = "window.relicriderGrabOk = allowed;")
    private static native void setGrabAllowed(boolean allowed);

    /**
     * Read a frame after the lock went: a tab switch or alt-tab has taken the focus by then, Esc leaves it on the
     * page. F8's own release (toggleWantRaw) is not an Esc.
     */
    @JSBody(script = "var f8 = window.relicriderF8Release; window.relicriderF8Release = false;"
            + "return !f8 && document.hasFocus() && !document.hidden;")
    private static native boolean lostToEsc();

    @JSBody(script = "return '' + window.relicriderLock;")
    private static native String lockMode();

    @JSBody(script = "window.relicriderWantRaw = !window.relicriderWantRaw;"
            + "window.relicriderLock = 'none: click to grab ' + (window.relicriderWantRaw ? 'raw' : 'plain');"
            + "window.relicriderF8Release = true;"
            + "if (document.exitPointerLock) document.exitPointerLock();")
    private static native void toggleWantRaw();

    /**
     * Console, plus a GET to the page's own server so a local probe run can read it from the server
     * log; only from a local server, so a hosted build (itch.io) doesn't send a request on every R.
     */
    @JSBody(params = "line", script = "console.log(line);"
            + "var h = location.hostname; if (h !== 'localhost' && h !== '127.0.0.1' && h !== '[::1]' && h !== '::1') return;"
            + "try { fetch('__probe?' + encodeURIComponent(line)).catch(function () {}); } catch (e) {}")
    private static native void sendReport(String line);
}
