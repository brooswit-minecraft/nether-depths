# Overlay fortress

`netherdepths:nether_floor_overlay_fortress` is a Nether fortress for the Overworld
Nether-floor overlay's band. It exists so the band supports Nether play (wart, blazes, a
Nether brick structure), not just looks like the Nether. It is a small adapter around
vanilla's own `NetherFortressPieces`; the custom terrain, the real Nether and the
`nether_floor_overworld` preset (with its own `nether_floor_fortress`) are unchanged.

## Where it can start

The structure set is a random spread (spacing 27, separation 4, like vanilla's Nether
complex) over Overworld biomes, so the attempt runs in every Overworld. It returns no start
unless all of these hold:

1. The generator is a `NoiseBasedChunkGenerator` that is not the preset's, and the overlay is
   registered and on for this dimension (`NetherFloorOverlayRegistry.activeFor`). In a world
   with the overlay off, in the real Nether and in the preset world, it never starts. That is
   the control.
2. `netherFloorOverlayFortress` is on (default true).
3. **Every piece fits the band across its whole footprint.** The full vanilla piece layout is
   built first. For every column under every piece the terrain's own carve top is computed
   the same way the terrain computes it (the minimum-filtered, blurred seam grid, capped by
   the raw seam), and the fortress is given the highest base where every piece's top row is
   below its lowest column's carve top. If that base is below the band's first carved row
   (5 rows above the actual min Y, so bedrock stays), there is no start. Otherwise a base is
   picked at random between the two and every piece is moved there. The start fitting is not
   enough: a far piece that does not fit rejects the whole fortress.
4. The band's own biome at the start piece (as the overlay resolves it, not the Overworld
   biome source) is in `#minecraft:has_structure/nether_fortress`.
5. **No piece is in, under or beside preserved Deep Dark.** Every quart cell from the first
   carved row up to two cells above each piece, and two cells out on each side, is checked
   against the Overworld biome source; one Deep Dark cell rejects the fortress.

Starts considered, accepted and rejected (by band, biome or Deep Dark) are counted since the
server started, and `/netherdepths fortress` prints them.

## Keeping the pieces after later passes

The overlay's margin carve, native lava sea, its rims and the band features run at the
decoration step, after structures. They skip exactly the blocks the fortress wrote (its
`StructureStart.placeInChunk` writes are recorded per chunk, in memory), so corridors are not
carved through, flooded or decorated over. Parts of a piece's box the fortress did not write
are carved as usual. Nether surface rules and quartz also skip recorded blocks, since other
overlay structures write netherrack. While its pillars are placed, terrain reads in the band's
unblended rows answer with the final Nether terrain, so pillars reach the final floor (see
`overworld-nether-floor-overlay-structures.md`).

## Checking it on a fresh world

Builds and live checks are for the reviewer and JW; none of this was run in this change. Use
a fresh disposable world for each run and never an existing save.

1. FreeTerraForged, seed 500500500, overlay on, native lava at its default (off).
2. Teleport into the band and run `/locate structure netherdepths:nether_floor_overlay_fortress`.
   Go to it so its chunks load, then run `/netherdepths fortress 8`.
3. Expect: at least one start; pieces inside the band and clear of Deep Dark both equal to
   the piece count; nether bricks above 0; at least one `CastleStalkRoom` with wart and soul
   sand, or a loot chest; at least one `MonsterThrone` with a blaze spawner; and "fortress
   list, blazes included". Then stand in the throne room in survival at night and watch the
   spawner and the corridors for blazes.
4. Control: a second fresh FreeTerraForged world with the same seed and the overlay off. Run
   `/netherdepths fortress`; it should say the overlay fortress cannot start here, and
   `/locate` should find none.
5. Optional: the real Nether in either world should show vanilla fortresses only, and
   `/netherdepths fortress` there should say it cannot start.

Ghasts are expected in the band's Nether biomes from their spawn lists but are not claimed
until someone sees one.

## Known limits

- With native lava on, a neighbour chunk decorated before the fortress reached it cannot rim
  its lava next to the fortress's later air.
- The record of fortress blocks is in memory only. If a neighbour is reloaded from disk
  partway through generation, band features there could reach into the fortress.
- Glowstone's post-load pass can still decorate fortress ceilings, as it can in vanilla.
- Whether FreeTerraForged's biome ids are all vanilla, so that the Overworld biome tag
  matches, has not been checked live.
