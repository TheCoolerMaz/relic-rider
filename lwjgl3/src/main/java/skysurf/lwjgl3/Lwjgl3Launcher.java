package skysurf.lwjgl3;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import skysurf.SkySurfGame;

/** ./gradlew lwjgl3:run   (flags: -Pshot, -PshotAt, -Pmoves; see build.gradle) */
public class Lwjgl3Launcher {
    public static void main(String[] args) {
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Sky Surf (prototype)");
        config.setWindowedMode(1280, 720);
        config.useVsync(true);
        config.setForegroundFPS(0);
        config.setSamples(4);
        if (System.getProperty("skysurf.shot") != null) config.setInitialVisible(false);
        new Lwjgl3Application(new SkySurfGame(), config);
    }
}
