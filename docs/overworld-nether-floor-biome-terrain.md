# Per-biome terrain in the overlay band

Until this change every Nether biome in the Overworld Nether-floor overlay's band had the same
shape: vanilla Nether `final_density`, sampled at the band-relative height `t = y - bandLowerY`
and called solid above 0.390625. Only the surface blocks, features and mobs told the biomes
apart. Now each of the five Nether biomes has its own height and shape profile, blended
smoothly where biomes meet. Basalt Deltas keeps the old shape exactly and is the reference.

| Biome | Shape | floorShift | stretch | openBias | pillar | roll | flatten |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Basalt Deltas | the band's earlier shape, unchanged | 0 | 0 | 0 | 0 | 0 | 0 |
| Nether Wastes | rugged and layered, thicker floors, many floor-to-ceiling pillars | -1 | +0.40 | +0.04 | 0.95 | 2 | 0 |
| Crimson Forest | tall canopy room over strongly rolling floors | -2 | -0.20 | -0.01 | 0 | 5 | 0 |
| Warped Forest | the tallest, most open forest room over gently rolling, flatter floors | 0 | -0.35 | -0.015 | 0 | 3 | 0.10 |
| Soul Sand Valley | low, wide, flat floors under tall open space | +2 | -0.45 | -0.02 | 0 | 0.5 | 0.25 |

Any other biome a data pack adds to the Nether parameter list uses the reference shape.

## What the parameters do

All of them act on the Nether density before the band's thresholds and boundary blending, so
the seam, the Deep Dark blend and the preserved bottom rows work exactly as before
(`NetherFloorTerrainProfiles`, `NetherFloorProfiledDensity`).

- **floorShift, roll**: blocks added to the sample height. Vanilla's floor ramp runs from
  Nether y -8 (solid) to 24 (open noise), so a positive shift samples higher in the ramp and the
  floor sits lower; a negative one raises it. `roll` is the amplitude of a slow seeded noise
  (wavelength about 64 blocks) added to the shift, which makes rolling floors. The total is
  clamped to [-8, +3] so floors never sink into the five preserved bottom rows.
- **stretch**: above band-relative height 24 (the top of the floor ramp) the sample height
  grows by `1 + stretch` per block. Below 0 the caverns are taller and more open; above 0 they
  are compressed and more layered.
- **openBias**: added to the density everywhere; negative opens the terrain a little.
- **pillar**: added to the density where a seeded pillar noise (wavelength about 8 blocks) is
  high, which makes solid columns from floor to the carve top.
- **flatten**: pushes the density up just below and down just above the floor line (sample
  height 9 +- 4), which makes floors flatter and wider.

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
noise reads per non-reference column. Basalt Deltas-only chunks skip the noises and use the old
density call.

## Checking

`NetherFloorTerrainProfilesTest` (no boot) checks that a Basalt Deltas column gives the same
density bits as the old formula at every height, that every block of every Basalt Deltas cell
in a mixed five-biome layout is the reference, that neighbouring chunks (and a wider, differently
aligned field) give identical parameters where they overlap, that no two neighbouring columns in
a 384 by 384 area (every chunk border included) differ by more than 0.25 blocks of floor shift,
1.5 blocks of band-top sample height or 0.005 of bias, and that each other biome really changes
the density.

On a disposable world (never an existing save), compare the floor and headroom of the five
biomes in the band with the setting on and off at the same coordinates.
