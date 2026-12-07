# Sky Surf

Flying-surfboard prototype (libGDX 1.14.2, Java 11, desktop only). Read `prototype-brief.md` first:
it holds the question under test, the numbers, playtest notes and the keep/kill decision.

- `./gradlew build` runs the flight-model tests (`core/src/test`); keep them passing.
- Visual checks: `./gradlew lwjgl3:run -Pshot=/abs/out.png -PshotAt=<s> -Pmoves="<script>"`
  (see README). Write shots outside `assets/`.
- Every feel number lives in `Tunables.java` with the same defaults in `assets/tunables.json`;
  change both together.
- Local axes: nose -Z, deck normal +Y, right rail +X. `BoardInput.tail` +1 = D = nose right.
