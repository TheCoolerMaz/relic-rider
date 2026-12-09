package relicrider.lwjgl3;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Window;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3WindowAdapter;
import com.badlogic.gdx.Gdx;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import relicrider.MotionAccumulator;
import relicrider.MouseMotion;
import relicrider.RelicRiderGame;

/** ./gradlew lwjgl3:run   (flags: -Pshot, -PshotAt, -Pmoves, -Pplanet; see build.gradle) */
public class Lwjgl3Launcher {
    public static void main(String[] args) {
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Relic Rider (prototype)");
        config.setWindowedMode(1280, 720);
        config.useVsync(System.getProperty("relicrider.bench") == null);   // the bench times uncapped frames
        config.setForegroundFPS(0);
        config.setSamples(4);
        config.setPauseWhenLostFocus(true);   // alt-tab pauses into the menu (RelicRiderGame.pause)
        if (System.getProperty("relicrider.shot") != null || System.getProperty("relicrider.bench") != null) config.setInitialVisible(false);
        // Raw (unaccelerated) mouse motion while the cursor is grabbed, as the web build requests
        // from the browser. F8 switches to accelerated motion to compare on the HUD readout.
        final long[] handle = new long[1];
        // libGDX keeps only the last cursor event's delta per frame (~7% of a 1000 Hz mouse);
        // a callback chained in front of libGDX's adds up every event instead.
        final MotionAccumulator motion = new MotionAccumulator();
        final boolean[] wasCaught = new boolean[1];
        // F8 cycles raw -> plain (OS cursor motion) -> legacy (plain through libGDX's own
        // last-event delta: the input every tuning round before 2026-12-07 was made with).
        final int[] mode = {0};
        final String[] modeNames = {"raw (device counts)", "plain (cursor pixels)", "legacy (libGDX last-event delta)"};
        MouseMotion mouse = new MouseMotion() {
            private void checkGrab() {
                boolean caught = Gdx.input.isCursorCatched();
                if (caught != wasCaught[0]) { motion.restart(); wasCaught[0] = caught; }
            }
            @Override public float takeX() {
                checkGrab();
                float v = motion.takeX();
                return mode[0] == 2 ? Gdx.input.getDeltaX() : v;
            }
            @Override public float takeY() {
                float v = motion.takeY();
                return mode[0] == 2 ? Gdx.input.getDeltaY() : v;
            }
            @Override public String mode() {
                if (handle[0] == 0) return "";
                String p = GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_WAYLAND ? "Wayland" : "X11";
                return "desktop GLFW " + p + ": " + modeNames[mode[0]];
            }
            @Override public void toggleRaw() {
                if (handle[0] == 0 || !GLFW.glfwRawMouseMotionSupported()) return;
                mode[0] = (mode[0] + 1) % 3;
                GLFW.glfwSetInputMode(handle[0], GLFW.GLFW_RAW_MOUSE_MOTION, mode[0] == 0 ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
                motion.restart();
            }
        };
        config.setWindowListener(new Lwjgl3WindowAdapter() {
            @Override public void created(Lwjgl3Window window) {
                handle[0] = window.getWindowHandle();
                final GLFWCursorPosCallback[] libgdx = new GLFWCursorPosCallback[1];
                libgdx[0] = GLFW.glfwSetCursorPosCallback(handle[0], (w, x, y) -> {
                    motion.position(x, y);
                    if (libgdx[0] != null) libgdx[0].invoke(w, x, y);   // libGDX still gets its events
                });
                boolean supported = GLFW.glfwRawMouseMotionSupported();
                if (supported) GLFW.glfwSetInputMode(handle[0], GLFW.GLFW_RAW_MOUSE_MOTION, GLFW.GLFW_TRUE);
                int p = GLFW.glfwGetPlatform();
                System.out.println("[RelicRider] mouse input: GLFW " + GLFW.glfwGetVersionString() + ", platform "
                        + (p == GLFW.GLFW_PLATFORM_WAYLAND ? "Wayland" : p == GLFW.GLFW_PLATFORM_X11 ? "X11 (XWayland under Hyprland)" : String.valueOf(p))
                        + ", raw motion supported " + supported);
            }
        });
        new Lwjgl3Application(new RelicRiderGame(mouse), config);
    }
}
