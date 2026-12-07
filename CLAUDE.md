# Sky Surf

Flying-surfboard prototype (libGDX 1.14.2, Java 11, desktop only). Read `prototype-brief.md` first:
it holds the question under test, the numbers, playtest notes and the keep/kill decision.

- `./gradlew build` runs the flight-model tests (`core/src/test`); keep them passing.
- Visual checks: `./gradlew lwjgl3:run -Pshot=/abs/out.png -PshotAt=<s> -Pmoves="<script>"`
  (see README). Write shots outside `assets/`.
- Every feel number lives in `Tunables.java` with the same defaults in `assets/tunables.json`;
  change both together.
- Local axes: nose -Z, deck normal +Y, right rail +X. `BoardInput.tail` +1 = D = slide right (carves right when held).
- The flight model ports Do a Barrel Roll (vanilla elytra glide + the mod's thrust, banking,
  righting). Its source is cloned, gitignored, in `reference/do-a-barrel-roll`
  (`git clone --depth 1 https://codeberg.org/enjarai/do-a-barrel-roll.git reference/do-a-barrel-roll`);
  key files: `mixin/client/LivingEntityMixin.java` (thrust), `flight/RotationModifiers.java`
  (banking, righting), `config/ModConfig.java` (defaults). Vanilla's elytra code is not in it.
