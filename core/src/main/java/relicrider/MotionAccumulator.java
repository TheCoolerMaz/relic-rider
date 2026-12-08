package relicrider;

/**
 * Adds up mouse motion from every cursor event between two reads. libGDX's desktop backend
 * (DefaultLwjgl3Input, 1.14.2) and gdx-teavm 1.6.2 both store each event's delta instead of adding
 * it, so a game that reads the delta once per frame sees only the last event: with a 1000 Hz
 * mouse at 60 fps that is ~7% of the motion (measured with scripts/mouse_probe.py: 600 counts
 * sent, 42 received). Plain maths, no Gdx.* calls.
 */
public final class MotionAccumulator {
    private double sumX, sumY, lastX, lastY;
    private boolean hasLast;

    /** A cursor-position event (absolute, as GLFW reports it while the cursor is grabbed). */
    public synchronized void position(double x, double y) {
        if (hasLast) {
            sumX += x - lastX;
            sumY += y - lastY;
        }
        lastX = x;
        lastY = y;
        hasLast = true;
    }

    /** A relative-motion event (the browser's movementX/Y). */
    public synchronized void movement(double dx, double dy) {
        sumX += dx;
        sumY += dy;
    }

    /** Motion since the last take, then zero. */
    public synchronized float takeX() { float v = (float) sumX; sumX = 0; return v; }
    public synchronized float takeY() { float v = (float) sumY; sumY = 0; return v; }

    /** Forget the last position and anything pending: grabbing or releasing the cursor moves it. */
    public synchronized void restart() {
        hasLast = false;
        sumX = sumY = 0;
    }
}
