# Exposed Overworld fluids next to the Nether-floor overlay

Reported on FreeTerraForged seed `500500500` with Nether Depths v0.3.0: a
bright lava block in the deepslate ceiling over an overlay cavern, with no
stream below it.

## Cause (from the code)

Vanilla gives a generated fluid an update only when its noise filler or a
carver leaves it next to an opening. Lava and water sealed inside solid rock
get none, and do not need one. The overlay then carves air below the seam,
including right under the original ceiling. It wrote only netherrack and air
and never scheduled a fluid update, so a sealed Overworld lava block that the
carve opened stayed frozen until something nearby changed. That matches
John's neighbouring block update making it flow.

This is not about native Nether lava. The overlay places no fluid of its own
(no lava sea, no lava pools); that stays a separate change.

## Fix

When the carve writes air where the block was not air before, it records the
position. Air written over an existing Overworld cave opens nothing and is not
recorded, so fluids that already faced that cave keep their state. Afterwards
each fluid that can flow into newly opened air (above or beside it, never
below) gets one normal fluid tick:

- In the chunk being generated, the tick goes in that chunk's own tick list,
  once after the deep carve and once after the near-seam carve.
- Across a chunk edge, it is scheduled at decoration time through the
  generation region, only for neighbour chunks the region already holds.
  Both carve passes add their newly opened edge blocks to a small mask kept
  on the chunk (the deep carve runs at noise time, before decoration). Only
  edge blocks in that mask, and still air, wake the fluid across the edge.
  The mask is removed once used.

Nothing is loaded or force-loaded. Only chunks being generated are touched,
so existing saves keep what they have. Scheduled ticks run only once the
chunk is ticking, so the fluid then follows the normal fluid rules, including
those of a fluid mod such as Flowing Fluids.

## `/netherdepths exposedfluids [radius]`

Permission level 2. Radius in chunks, default 4, maximum 8. It reads only
chunks that are already loaded and writes nothing.

It counts fluid source blocks in the band that have air directly below or
beside them, by lava or water and by where the source sits:

- `ABOVE_SEAM` and `DEEP_DARK_CELL`: original Overworld terrain. A source here
  facing overlay air with no fluid update is the frozen case.
- `CARVED`: below the seam in carved Nether terrain. The overlay never puts a
  fluid there, so anything here came from something else (vanilla carvers or
  features, or a future native Nether lava pass).

Each line gives sources facing overlay air with no update, facing overlay air
with an update pending, and facing other air with no update (vanilla's own
baseline), plus up to three example coordinates.

### Reproducing

Use a fresh, disposable FreeTerraForged world with seed `500500500`, not an
existing save and not the live playtest, and make no edits. Do it once
without Flowing Fluids and once with it.

The server config `netherdepths-overlay-server.toml` has
`netherFloorOverlayExposedFluidUpdates` (default `true`). Setting it to
`false` before the world generates (for example through `defaultconfigs/`)
restores the old behaviour, so the bug and the fix can be compared with the
same jar.

1. In a world generated with `netherFloorOverlayExposedFluidUpdates = false`,
   fly to an area below the seam and run `/netherdepths exposedfluids 6`. A
   non-zero "facing overlay air with no fluid update" count under
   `lava ABOVE_SEAM` confirms the bug.
2. In a new world with the same seed and the default `true`, run the same command
   right after the chunks load (sources should show as having an update
   pending or already be flowing), then again after a few seconds. The
   no-update count facing overlay air should be zero.
