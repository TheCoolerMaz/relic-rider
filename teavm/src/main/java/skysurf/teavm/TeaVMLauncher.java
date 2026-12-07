package skysurf.teavm;

import com.github.xpenatan.gdx.teavm.backends.web.WebApplication;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplicationConfiguration;
import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Window;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.events.MouseEvent;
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
        final double[] motion = new double[2];
        Window.current().getDocument().addEventListener("mousemove", (EventListener<MouseEvent>) e -> {
            motion[0] += e.getMovementX();
            motion[1] += e.getMovementY();
        });
        grabRawOnClick();
        MouseMotion mouse = new MouseMotion() {
            @Override public float takeX() { float v = (float) motion[0]; motion[0] = 0; return v; }
            @Override public float takeY() { float v = (float) motion[1]; motion[1] = 0; return v; }
            @Override public boolean grabsOnClick() { return true; }
        };
        new WebApplication(new SkySurfGame(mouse), config);
    }

    /**
     * Pointer lock with unadjustedMovement (raw, unaccelerated motion), requested inside the click
     * itself so the browser counts it as a user gesture; the desktop build reads raw GLFW motion
     * to match. Falls back to plain pointer lock where the option is refused (Firefox, Safari).
     */
    @JSBody(script = "var c = document.getElementById('canvas');"
            + "c.addEventListener('mousedown', function () {"
            + "  if (document.pointerLockElement === c) return;"
            + "  var p;"
            + "  try { p = c.requestPointerLock({ unadjustedMovement: true }); } catch (e) { p = null; }"
            + "  if (p && p.then) {"
            + "    p.then(function () { console.log('SkySurf: raw pointer lock'); },"
            + "           function (e) { console.log('SkySurf: raw pointer lock refused (' + e.name + '), using plain'); c.requestPointerLock(); });"
            + "  } else if (p === null) { c.requestPointerLock(); }"
            + "});")
    private static native void grabRawOnClick();
}
