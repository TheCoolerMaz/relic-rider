package relicrider;

import com.badlogic.gdx.utils.Array;

/**
 * Replays input from a string, for capture runs and smoke checks. Segments are separated by
 * ';', each "start-end:token,token" in seconds of sim time. Tokens: W, A, D, F (fire), mx=N, my=N
 * (pixels per step). Example: "0-20:W;1-1.2:mx=10;3-3.1:my=5".
 */
public final class ScriptedInput {
    private static final class Seg {
        float start, end; boolean w, fire; int tail; float mx, my;
    }

    private final Array<Seg> segs = new Array<>();

    public ScriptedInput(String script) {
        for (String part : script.split(";")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            int colon = part.indexOf(':');
            String[] range = part.substring(0, colon).split("-");
            Seg s = new Seg();
            s.start = Float.parseFloat(range[0]);
            s.end = Float.parseFloat(range[1]);
            for (String tok : part.substring(colon + 1).split(",")) {
                tok = tok.trim();
                if (tok.equalsIgnoreCase("W")) s.w = true;
                else if (tok.equalsIgnoreCase("F")) s.fire = true;
                else if (tok.equalsIgnoreCase("A")) s.tail = -1;
                else if (tok.equalsIgnoreCase("D")) s.tail = 1;
                else if (tok.startsWith("mx=")) s.mx = Float.parseFloat(tok.substring(3));
                else if (tok.startsWith("my=")) s.my = Float.parseFloat(tok.substring(3));
                else throw new IllegalArgumentException("unknown script token: " + tok);
            }
            segs.add(s);
        }
    }

    public void fill(float time, BoardInput in) {
        in.clear();
        for (Seg s : segs) {
            if (time < s.start || time >= s.end) continue;
            in.thrust |= s.w;
            in.fire |= s.fire;
            if (s.tail != 0) in.tail = s.tail;
            in.mouseDx += s.mx;
            in.mouseDy += s.my;
        }
    }
}
