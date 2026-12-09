# Store page art (itch.io)

- `cover.png`: the itch cover, 630x500 (itch's recommended size); `cover_907x720.png` is the same crop at full resolution.
- `screenshot_eclipse.png`: the uncropped 1280x720 frame.

Captured from Free flight in the Eclipse look, with no HUD (2026-12-09):

    ./gradlew lwjgl3:run -Plook=eclipse -Phud=false -Prace=false -Pdogfight=false -Ppursuit=false \
        -PspawnSun=14 -Pmenu=ikfly@150@6@0.9 -PshotAt=3 -Pmoves="0-20:W" -Pshot=/abs/out.png

The cover is that frame cropped from x = 190 (907x720), then scaled down to 630x500.
