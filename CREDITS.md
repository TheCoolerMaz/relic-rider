# Credits

## Music

All five tracks are by Nick (TheCoolerMaz), generated with [Suno](https://suno.com), 2026.
They are in `assets/music`, encoded to OGG from the original WAVs.

| File | Title |
|------|-------|
| `red-star-orbit.ogg` | Red Star Orbit |
| `snowboard-mix.ogg` | 90s PS2 Snowboard Mix |
| `arpeggiated-abyss.ogg` | Arpeggiated Abyss |
| `concrete-jungle.ogg` | Concrete Jungle |
| `dark-minimal-techno.ogg` | Dark Minimal Techno |

## Flight model

The thrust and banking formulas (and the optional righting) in `FlightModel` are adapted from
[Do a Barrel Roll](https://codeberg.org/enjarai/do-a-barrel-roll) by enjarai, a Minecraft mod
(GPL-3.0). The optional glide mode (`liftScale` > 0) is modelled on Minecraft's elytra flight.

## Fonts

Inter, copyright (c) 2016 The Inter Project Authors (github.com/rsms/inter), under the SIL Open Font License 1.1
(`assets/fonts/OFL.txt`).

## Sound effects

The wind, gun, booms and whoosh are synthesised in code (`WindSynth`).

## Libraries shipped in the builds

- [libGDX](https://libgdx.com) 1.14.2, Apache License 2.0; the web build also carries its built-in
  LSans bitmap font (`lsans-15`) and default 3D shaders.
- [LWJGL 3](https://www.lwjgl.org) (desktop), BSD 3-Clause.
- [gdx-teavm](https://github.com/xpenatan/gdx-teavm) 1.6.2 (web), Apache License 2.0, including
  its loading logo (`startup-logo.png`); compiled with [TeaVM](https://teavm.org), Apache License 2.0.
- [howler.js](https://howlerjs.com) 2.2.4 (web audio), (c) 2013-2020 James Simpson of GoldFire
  Studios, MIT License.
