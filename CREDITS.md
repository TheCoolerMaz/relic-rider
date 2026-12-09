# Credits

The code is licensed under the GNU General Public License v3.0 (`LICENSE`): the flight model is adapted from
Do a Barrel Roll, which is GPL-3.0. The art (models, rigs, animations, textures) and the music are not covered
by it; they belong to their authors (below), all rights reserved.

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

## Art

3D modelling, rigging and animation by **Cansel Temizkan**, in [Blender](https://www.blender.org); the build
scripts are in `art/`.

The textures are generated, and some of the models started from generated images and meshes, all made locally
with [ComfyUI](https://www.comfy.org):

- **The surfer** (`assets/models/surfer.skin`, `surfer_skin.png`): her concept image was refined with
  FLUX.2 (Black Forest Labs) and turned into a textured high-poly mesh with Pixal3D and TRELLIS.2 (Microsoft).
  The game mesh is a hand retopology of it, rigged and animated by hand; her skin texture is baked from the
  generated mesh's colours, the jumpsuit painted over it.
- **Her hair** (`surfer.hair`, `surfer_hair.png`): hair cards rendered procedurally in Blender
  (`art/surfer/make_hair_cards.py`), shaped after Nick's sketch.
- **Props** (turret, balloon, core and their `*_detail.png`, `ring.png`): modelled in Blender after FLUX.2
  refines of renders of the blockouts; the detail maps are FLUX.2 texture swatches made seamless
  (`art/props/tile.py`) and bakes from Pixal3D + TRELLIS.2 meshes of the same images (`art/props/bake.py`).
- **Scenery** (spires, needles, arches, mesas and the rest): modelled procedurally in Blender (`art/pillars`).

The sky, terrain, clouds, rings and effects are drawn by the game's own shaders and code.

## Flight model

The thrust and banking formulas (and the optional righting) in `FlightModel` are adapted from
[Do a Barrel Roll](https://codeberg.org/enjarai/do-a-barrel-roll) by enjarai, a Minecraft mod
(GPL-3.0).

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
