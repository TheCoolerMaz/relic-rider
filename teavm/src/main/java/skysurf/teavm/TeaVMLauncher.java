package skysurf.teavm;

import com.github.xpenatan.gdx.teavm.backends.web.WebApplication;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplicationConfiguration;
import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Window;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.events.MouseEvent;
import skysurf.MotionAccumulator;
import skysurf.MouseMotion;
import skysurf.SkySurfGame;

/** Browser entry point, compiled to JavaScript by gdx-teavm (see teavm/build.gradle). */
public class TeaVMLauncher {
    public static void main(String[] args) {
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
            @Override public void report(String line) {
                sendReport("[SkySurf] " + line + ", mousemove events " + events[0]);
                events[0] = 0;
            }
        };
        new WebApplication(new SkySurfGame(mouse), config);
    }

    /**
     * Pointer lock with unadjustedMovement (raw, unaccelerated motion), requested inside the click
     * itself so the browser counts it as a user gesture; the desktop build reads raw GLFW motion
     * to match. Falls back to plain pointer lock where the option is refused (Firefox, Safari).
     * F8 (toggleWantRaw) releases the lock; the next click re-grabs in the other mode, so the HUD
     * readout can compare raw and accelerated motion. window.skysurfLock says what was granted.
     */
    @JSBody(script = "var c = document.getElementById('canvas');"
            + "window.skysurfWantRaw = true; window.skysurfLock = 'none (click to grab)';"
            + "document.addEventListener('pointerlockchange', function () {"
            + "  if (document.pointerLockElement !== c) window.skysurfLock = 'none (click to grab)'; });"
            + "c.addEventListener('mousedown', function () {"
            + "  if (document.pointerLockElement === c) return;"
            + "  if (!window.skysurfWantRaw) {"
            + "    c.requestPointerLock(); window.skysurfLock = 'plain (browser motion)'; return; }"
            + "  var p;"
            + "  try { p = c.requestPointerLock({ unadjustedMovement: true }); } catch (e) { p = null; }"
            + "  if (p && p.then) {"
            + "    p.then(function () { window.skysurfLock = 'raw (unadjustedMovement granted)'; },"
            + "           function (e) { window.skysurfLock = 'plain (raw refused: ' + e.name + ')'; c.requestPointerLock(); });"
            + "  } else { window.skysurfLock = 'unknown (no promise; old browser)'; if (p === null) c.requestPointerLock(); }"
            + "});")
    private static native void grabRawOnClick();

    @JSBody(script = "return '' + window.skysurfLock;")
    private static native String lockMode();

    @JSBody(script = "window.skysurfWantRaw = !window.skysurfWantRaw;"
            + "window.skysurfLock = 'none: click to grab ' + (window.skysurfWantRaw ? 'raw' : 'plain');"
            + "if (document.exitPointerLock) document.exitPointerLock();")
    private static native void toggleWantRaw();

    /** Console, plus a GET to the page's own server so a local probe run can read it from the server log. */
    @JSBody(params = "line", script = "console.log(line);"
            + "try { fetch('__probe?' + encodeURIComponent(line)).catch(function () {}); } catch (e) {}")
    private static native void sendReport(String line);
}
