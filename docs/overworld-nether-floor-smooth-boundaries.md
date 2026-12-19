# Smooth boundaries for the Overworld Nether-floor overlay

The overlay used to switch between carved Nether terrain and untouched
original terrain with no transition, at two places:

- **Deep Dark cells.** Every 4x4x4 biome cell that the original generator
  makes Deep Dark is preserved as is, so its faces are flat and on the
  4-block grid. Next to a carved cavern that is a straight wall.
- **The seam.** Carving stopped at each column's seam, which can jump by many
  blocks between neighbouring columns (FreeTerraForged's continent field is
  stepped), and ended in a flat ceiling.

`/netherdepths cliffs` (separate change) measures which of these makes the
walls on a given world. This change smooths both.

## How

Near each boundary the carve blends the Nether terrain with the original
blocks (see `NetherFloorBoundarySmoothing`). With a weight `w` from 0 (pure
Nether) to 1 (original), a block is solid when
`(1 - w) * (netherDensity - 0.390625) + w * (original solid ? 0.5 : -0.5) > 0`.
Where the original side dominates (`w >= 0.5`) and the blend agrees with the
original block, the original block is kept, so original rock, caves and
fluids continue into the blend instead of being swapped for netherrack or
air of the same shape.

- **Deep Dark weight.** Deep Dark status on the quart-cell grid (from the
  generator's own biome source, which also covers neighbouring chunks
  without loading them) is box-blurred over 2 cells, read back per block by
  trilinear interpolation, and remapped to reach 1 on a Deep Dark face. The
  ramp is about 10 blocks wide. Deep Dark cells themselves are still never
  written.
- **Seam.** The carve's top is a smoothed seam: a min filter then a box blur
  of the seam over a 4-block grid, each 12 blocks wide. It is never above the
  real seam, so nothing above the seam is ever written, and it changes
  gradually where the real seam jumps. The 8 blocks below it blend toward the
  original terrain, so caverns close up into the original rock instead of
  ending in a flat ceiling.
- **Floor.** The bottom 5 rows of the world (the overlay's first row and the
  4 above it) are left to the original generator, so its own bedrock
  gradient survives. The actual min Y is still read from the level.

Both grids are world-aligned with enough margin that neighbouring chunks
compute identical values at their shared edge.

## Cost

Per chunk and per carve pass: 289 seam samples, and one Deep Dark test per
quart cell of the padded grid (about 2,200 cells for the default 64-block
band). Every cell is tested, never a coarser probe, so neighbouring chunks
always see the same Deep Dark cells near their shared edge. Each worker
thread keeps a bounded cache (32,768 cells) of recent answers, so the
second carve pass and neighbouring chunks, whose grids overlap, mostly reuse
them instead of asking the biome source again. The blur is skipped when the
grid holds no Deep Dark. No chunk is loaded.

## Side effects to know about

- Between the smoothed carve top and the real seam the terrain is original,
  while the biome there can still be a Nether biome (biomes use the real
  seam). Features and surface work in later changes should treat that slice
  as original terrain.

## Checking

On a fresh, disposable FreeTerraForged world with seed `500500500` (never an
existing save or the live playtest), compare `/netherdepths cliffs 6` with
and without this change at the same spot: `DEEP_DARK_CELL` and `SEAM` walls
and their share on 4-block lines should drop, and the bottom rows should show
the original bedrock gradient.
