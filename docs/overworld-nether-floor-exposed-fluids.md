# Exposed Overworld fluids next to the Nether-floor overlay

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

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

The command is a locator, not a pass or fail test. It decides what is overlay
air from the blocks as they are now, and it only looks for a pending tick, so
it cannot tell air the overlay newly carved from an Overworld cave that was
already there, or a tick that already fired from one that was never
scheduled. A count of zero can also mean that no matching source was in range.
Use its example coordinates to find sources to compare, and judge the fix by
the comparison below.

### Reproducing and accepting

Use fresh, disposable FreeTerraForged worlds with seed `500500500`, not an
existing save and not the live playtest, and make no block edits. Keep the
overlay on and native lava off (`netherFloorOverlayNativeLava`, off by
default where it exists). The only setting that differs between the two
worlds is `netherFloorOverlayExposedFluidUpdates` in
`netherdepths-overlay-server.toml`, set before the world generates (for
example through `defaultconfigs/`).

1. Generate world OFF with `netherFloorOverlayExposedFluidUpdates = false`.
   Go below the seam and run `/netherdepths exposedfluids 6`. Pick one or more
   lava sources listed under `lava ABOVE_SEAM` facing overlay air with no
   update, ideally in the ceiling right over the cavern, and write down their
   exact coordinates. Also write down one source listed as facing other air
   (an edge against a cave that was already there).
2. Generate world ON with the same seed and the default `true`.
3. In both worlds, stand near each written-down coordinate so the chunks are
   loaded and ticking, and wait a few seconds without touching any block.
4. Accept the fix only if, at each ceiling source's identical coordinates:
   - world OFF has the source with air directly below it, and
   - world ON has actual flowing (non-source) lava directly below it.
5. The old-air edge source should look the same in both worlds.

Do the comparison once without Flowing Fluids and once with it. With Flowing
Fluids, "flowing lava below" follows that mod's own rules, so judge that the
source moved at all in world ON and stayed put in world OFF.

Do not score the aggregate count from the command.
