package skysurf.teavm;

import com.github.xpenatan.gdx.teavm.backends.web.WebApplication;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplicationConfiguration;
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
        // stores, it does not add), so a 1000 Hz mouse lost most of its motion and felt several
        // times slower than desktop. Add up every event's movement here instead.
        final double[] motion = new double[2];
        Window.current().getDocument().addEventListener("mousemove", (EventListener<MouseEvent>) e -> {
            motion[0] += e.getMovementX();
            motion[1] += e.getMovementY();
        });
        MouseMotion mouse = new MouseMotion() {
            @Override public float takeX() { float v = (float) motion[0]; motion[0] = 0; return v; }
            @Override public float takeY() { float v = (float) motion[1]; motion[1] = 0; return v; }
        };
        new WebApplication(new SkySurfGame(mouse), config);
    }
}
