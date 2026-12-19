# Cubic cliffs in the Overworld Nether-floor overlay

Reported on FreeTerraForged seed `500500500` with Nether Depths v0.3.0:
tall, straight, blocky walls below the seam. This note records what the
code says each candidate cause can produce, and the read-only command that
measures which one the walls actually come from. Slants collision is not
assumed; it is not one of the candidates because the overlay never reads or
writes slant blocks.

## Candidates

| Cause | Mechanism | Shape it can make |
|---|---|---|
| Deep Dark cell preservation | `NetherFloorOverlayTerrain` skips every block whose 4x4x4 biome cell is `deep_dark`, so original terrain survives in whole cells beside carved Nether air. | Walls on 4-block cell lines, as tall as the carved cavern beside them. Under FreeTerraForged, `UndergroundBiomeBanding` places deep cave biomes in large 3D cells (about 225 blocks across), so Deep Dark regions in the band are big and their edges are long. |
| Seam | The overlay stops at `floor(seam)`; the seam follows the active generator's continentalness. | Steps where the seam jumps. FreeTerraForged's continent field is categorical (deep ocean, ocean, coast, inland), so the seam is flat inland and jumps at category edges. Curved in plan, not cubic. |
| Direct thresholding | Nether `final_density` is sampled per block and thresholded to netherrack or air. | Smooth Nether cavern shapes. Vertical faces can occur, but not on a 4-block grid. |

Code reading points at Deep Dark cell preservation as the likely cause of
cube-shaped walls. That is a hypothesis until the command below confirms it
on a disposable world.

## `/netherdepths cliffs [radius]`

Permission level 2. Radius in chunks, default 4, maximum 8.

It reads only chunks that are already loaded (it never loads, generates or
force-loads a chunk) and writes nothing. For every pair of horizontally
adjacent columns it finds vertical runs of at least 4 blocks where one side
is solid and the other is air, from the first overlay layer up to just above
the seam, and classifies each run:

- `DEEP_DARK_CELL`: the two sides differ in Deep Dark status somewhere along
  the run.
- `SEAM`: the run reaches within 2 blocks of the lower of the two seams.
- `THRESHOLD`: both sides are carved Nether cells and the run stays below the
  seam.
- `ABOVE_SEAM`: original terrain (above both seams, or inside one Deep Dark
  region).

For each class it reports the number of walls, the number of face blocks,
the share of walls that sit on 4-block biome cell lines, and the three
tallest examples as `x,bottom..top,z(axis)`. The same lines go to the server
log. A share near 100% means the walls are cell-shaped; about 25% is what
continuous terrain gives by chance.

A wall can be partly a preserved Deep Dark face and partly ordinary carve or
seam. Each wall is split where its Deep Dark situation changes and each
stretch is classified on its own, so face blocks are counted per stretch: a
4-block preserved cell in a 40-block wall adds 4 face blocks to
`DEEP_DARK_CELL`, not 40. The wall itself (its count, cell-line share and
example) goes to the class with the most rows, and a last line counts mixed
walls separately.

### Checking the report

On a fresh, disposable FreeTerraForged world with seed `500500500` (never an
existing save), stand over an area with the reported walls below the seam
and run `/netherdepths cliffs 6`. The answer to "where do the cubic cliffs
come from" is the class that holds the most face blocks with a high cell-line
share.
