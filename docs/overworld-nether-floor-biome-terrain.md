# Per-biome terrain in the overlay band

Until this change every Nether biome in the Overworld Nether-floor overlay's band had the same
shape: vanilla Nether `final_density`, sampled at the band-relative height `t = y - bandLowerY`
and called solid above 0.390625. Only the surface blocks, features and mobs told the biomes
apart. Now each of the five Nether biomes has its own height and shape profile, blended
smoothly where biomes meet. Basalt Deltas keeps the old shape exactly and is the reference.

| Biome | Shape | floorBias | roll | stretch | pillar | rough | roof | rim |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Basalt Deltas | the band's earlier shape, unchanged: a flat floor about 7 blocks up, open above | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Nether Wastes | rugged and raised: uneven floors with pockets, ledges and overhangs, floor-to-ceiling pillars, layered where the band is deep | +0.03 | 0.06 | +0.40 | 0.95 | 0.22 | 0 | 0 |
| Crimson Forest | rolling hills: the floor rises and falls by several blocks over tens of blocks | +0.04 | 0.28 | 0 | 0 | 0.03 | 0 | 0 |
| Warped Forest | a forest cavern: a level floor under a lower, domed ceiling (about 23 to 30 blocks up) with room for the fungi | 0 | 0.04 | 0 | 0 | 0.02 | 0.7 | 0 |
| Soul Sand Valley | a valley: banks up to about 7 blocks high where it meets other biomes, a flat low floor inside, clear space above | -0.01 | 0 | -0.45 | 0 | 0 | -0.3 | 1 |

Any other biome a data pack adds to the Nether parameter list uses the reference shape.

Vanilla itself gives every Nether biome the same terrain density (the Nether's `final_density`
does not read the biome); its biomes differ by surface blocks and features. These profiles are
this mod's own addition on top, so the band's biomes also differ in shape.

## What the parameters do

All of them act on the Nether density before the band's threshold and boundary blending, so
the seam, the Deep Dark blend and the preserved bottom rows work exactly as before
(`NetherFloorTerrainProfiles`, `NetherFloorProfiledDensity`).

With the band's threshold (0.390625, above vanilla's 0) the reference terrain is a flat floor
where the Nether's floor ramp crosses the threshold, about 7 blocks above the band's bottom, and
mostly open space above it up to the seam's taper. The parameters work with that:

- **floorBias**: added to the density everywhere. Near the floor ramp this moves the floor,
  roughly 3 blocks up per +0.05; negative values lower it towards the five preserved bottom rows
  (it cannot go below them). Higher up the density is far below the threshold, so the space
  above stays open.
- **roll**: amplitude of a slow seeded 2D noise (wavelength about 64 blocks) added like
  `floorBias`, which makes rolling floors.
- **stretch**: above band-relative height 24 (the top of the floor ramp) the sample height
  grows by `1 + stretch` per block. Below 0 the Nether's caverns are taller and more open;
  above 0 they are compressed and more layered. This only shows where the seam is high enough
  for the band to reach above height 24.
- **pillar**: added where a seeded pillar noise (wavelength about 8 blocks) is high, which
  makes solid columns from the floor to the carve top.
- **rough**: amplitude of a seeded 3D noise (wavelength about 16 blocks) added to the density,
  which makes rugged floors with pockets, ledges and overhangs, and a few blobs above them.
- **roof**: added above a ceiling line that starts 24 blocks up, raised or lowered by up to 6
  blocks with the roll noise and ramping in over 12 blocks, which closes the space into a
  domed cavern ceiling; a negative roof keeps that space clear instead. Only shows where the
  seam is above that line.
- **rim**: the biome's own share of the blend, `r`, from 0 outside it to 1 deep inside. The
  floor is raised by `0.12 * 4r(1 - r)`: banks about 7 blocks high where the biome meets its
  neighbours and a low floor inside, which makes a valley. Nothing changes outside the biome or
  deep inside it.

The floor cannot go below the five preserved bottom rows, so the valley is made by raising its
edges rather than lowering its middle.

## Blending and determinism

Nether biomes depend only on X and Z (the Nether's temperature and vegetation noises have
`y_scale` 0 and its other climate values are constant), so profiles are blended in 2D, per
quart column, from the biome the overlay's own Nether climate sampler gives that column, which
is the same sampler the band's biomes use. The parameters are a box blur over 7 by 7 quart
cells (28 blocks), read back per block by bilinear interpolation. Every node's value depends
only on world-aligned quart cells and the seed, never on the chunk being generated, so
neighbouring chunks compute identical values where they meet and generation order does not
matter. No chunk is loaded.

Basalt Deltas is dilated by 4 cells before the blur, so every block in a Basalt Deltas cell
reads exactly zero for every parameter and takes the old density call unchanged, bit for bit.
The transition to a neighbouring biome's profile therefore lies entirely on the neighbour's
side, starting about 8 blocks from the Basalt Deltas edge and complete about 32 blocks out.
Between two other biomes the blend is symmetric, about 12 blocks each side.

Everything that predicts the band before it is carved uses the same profiled density: the
fossil, ruined portal and portal frame floor searches and the final-terrain view that fortress
and bastion pieces read, so structures keep landing on the floors that are actually carved.

## Setting

`netherFloorOverlayBiomeTerrain` (in `netherdepths-overlay-server.toml`, on by default). Off
gives every biome the earlier shape. Like every overlay setting it only affects chunks
generated after the change, so an existing world keeps its generated chunks; turn it off for a
world made before this change if new chunks should continue the old shape exactly at their
borders.

## Cost

Per chunk and carve pass: one Nether-climate biome lookup per quart column of a 20 by 20 grid
(cached per worker thread, so neighbouring chunks mostly reuse them), a small blur, and two
noise reads per non-reference column, plus one 3D noise read per block where `rough` is not zero.
Basalt Deltas-only chunks skip the noises and use the old
density call.

## Checking

`NetherFloorTerrainProfilesTest` (no boot) checks that a Basalt Deltas column gives the same
density bits as the old formula at every height, that every block of every Basalt Deltas cell
in a mixed five-biome layout is the reference, that neighbouring chunks (and a wider, differently
aligned field) give identical parameters where they overlap, that no two neighbouring columns in
a 384 by 384 area (every chunk border included) differ by more than 1.5 blocks of band-top
sample height, 0.02 of bias (about one block of floor per block, on the valley banks), 0.01 of
roughness or 0.04 of roof, that the Soul Sand Valley banks peak at the biome edge and its inside
keeps the flat floor, that the Warped Forest roof
closes between 26 and 36 blocks up on a reference-like floor ramp while the open profiles stay
open, and that each other biome really changes the density.

On a disposable world (never an existing save), compare the floor and headroom of the five
biomes in the band with the setting on and off at the same coordinates.
