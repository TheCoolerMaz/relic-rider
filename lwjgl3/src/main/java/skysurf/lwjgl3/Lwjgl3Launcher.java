package skysurf.lwjgl3;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Window;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3WindowAdapter;
import org.lwjgl.glfw.GLFW;
import skysurf.SkySurfGame;

/** ./gradlew lwjgl3:run   (flags: -Pshot, -PshotAt, -Pmoves, -Pplanet; see build.gradle) */
public class Lwjgl3Launcher {
    public static void main(String[] args) {
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Sky Surf (prototype)");
        config.setWindowedMode(1280, 720);
        config.useVsync(true);
        config.setForegroundFPS(0);
        config.setSamples(4);
        if (System.getProperty("skysurf.shot") != null) config.setInitialVisible(false);
        // Raw (unaccelerated) mouse motion while the cursor is grabbed, as the web build requests
        // from the browser: otherwise desktop got the OS's accelerated motion and the browser the
        // unaccelerated one, and fast flicks turned the board far further on desktop.
        config.setWindowListener(new Lwjgl3WindowAdapter() {
            @Override public void created(Lwjgl3Window window) {
                if (GLFW.glfwRawMouseMotionSupported())
                    GLFW.glfwSetInputMode(window.getWindowHandle(), GLFW.GLFW_RAW_MOUSE_MOTION, GLFW.GLFW_TRUE);
            }
        });
        new Lwjgl3Application(new SkySurfGame(), config);
    }
}
