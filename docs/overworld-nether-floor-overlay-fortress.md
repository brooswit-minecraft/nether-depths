# Overlay fortress

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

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

6. **Its portal frame fits** (with `netherFloorOverlayFortressPortal` on, the default). The
   fortress base is capped so the guaranteed alcove below has every write below Y 0; with the
   default band in a -256 floor world the cap never binds, and in a -64 floor world it only
   lowers the highest allowed base by a row or so. A fortress where no frame fits does not
   start, so every fortress that generates has one.

Starts considered, accepted and rejected (by band, biome, Deep Dark or portal room) are counted
since the server started, with how many frames went to a landing, to an alcove and how many are
lit, and how many landings fitted but had no walkable route, and `/netherdepths fortress` prints
them.

## Its portal frame

Every overlay fortress that generates gets exactly one complete portal frame: the same piece as
the stand-alone frames in `overworld-nether-floor-portal-frames.md` (14 obsidian around a 2 by 3
interior, a blackstone floor, a landing pocket with two clear blocks in front and behind and five
of headroom, and its one-block shell). It is added to the fortress's own start, so:

- it is written by the fortress start, each chunk writing only its own part, exactly once
  whatever order the chunks generate in, and no chunk is ever loaded for it;
- its blocks are recorded like the fortress's, so the later overlay passes leave it alone;
- its place is fixed when the fortress starts, from a seed the fortress draws from its own random
  after its pieces are placed, so the pieces themselves are exactly as before.

Where it goes, in order (`NetherFloorOverlayFortressPortal`):

1. **A landing just outside the fortress, with a walkable route to it.** Twelve fixed places around
   the fortress's whole box, three on each side, each write box 2 blocks out from it and running
   along that side, tried in an order shuffled by the seed. A place is used only when both hold:
   - the stand-alone frames' own site rule passes there (a real floor on the band's pure Nether
     terrain, every write below Y 0, inside the band's unblended rows, clear of Deep Dark) with the
     floor no more than 6 rows above or below the start crossing's walkway floor;
   - a player on the start crossing's walkway can walk to the frame's pocket
     (`NetherFloorOverlayFortressRoute`, below). A pocket that fits but is sealed behind rock, or a
     ledge with no way up or across to it, fails this, and the next place is tried.
2. **The guaranteed fallback: an alcove off the start crossing.** The start piece is always
   vanilla's bridge crossing (19 by 19, a plus-shaped bridge with open corners, walkway floor on
   piece row 4). The frame stands in one of the four open corners with its floor level with the
   walkway; the pocket's column next to the arm replaces five blocks of the arm's one-block brick
   railing, so the alcove opens straight onto the walkway. The eight corner and facing options are
   tried in an order shuffled by the seed. The fortress fit already keeps the crossing in the band
   and clear of Deep Dark, and the base cap keeps the alcove below Y 0, so the first option passes.

At most 12 landing checks (each with at most one route search, made only once its site passes)
and 8 alcove checks are made, all on noise.

**The route to a landing.** The walk starts on the start crossing's walkway: it is the one
fortress walkway whose blocks are known exactly when the fortress starts, and every other piece
connects to it, so a route from it is a route from the fortress. Its openings to the cave are its
unconnected arm ends (vanilla leaves the start crossing's back arm without a child) and its
one-block brick railings, which a player can hop into an open corner. The search is a fixed-order
breadth-first walk over blocks:

- a player stands where the block underneath is solid and the feet and head blocks are clear;
- each step goes to a horizontal neighbour, level, one block up (with a clear block over the head
  first) or one block down, so every route can also be walked back;
- the band's terrain is read from the same noise the carve uses: solid where the pure Nether
  terrain is solid, clear where it is open; with native lava on, open blocks below the band's lava
  sea level (band Y 32) are the sea and are never walked through (the setting is read when the
  fortress starts); rows near the seam, cells near the Deep Dark blend and anything outside the band
  are treated as not known and are never walked on or through;
- inside the frame's own box, the blocks the frame writes (its shell keeps cave air as air and
  closes everything else); inside the crossing, its walkway, floor and railing; inside any other
  piece's box, or under its footprint where its pillars drop, nothing is walked: the route never
  claims a way through a piece it does not model block by block;
- it stays within 8 blocks around the crossing and the frame, 4 rows below and 6 above the
  lower and higher of the walkway and the pocket, and stops after 4096 standing places.

What it cannot see: blocks that later passes add, such as native band features (basalt columns,
delta lava pools and lava springs from features) and fluids that flow in later. Surface blocks
(soul sand, nylium, basalt and the like) stay solid floors. When no landing has a route, the
alcove is used: its connection is its layout, a pocket floor level with the walkway and a doorway
where its railing was.

**Lit or unlit.** Unlit is preferred: a frame is lit when the seed's roll falls under
`netherFloorOverlayFortressPortalLitChance` (default 0.25, so about one fortress in four) and
`netherFloorOverlayLitPortal` is on. A lit frame's portal blocks are noted on the chunk they are
written in and registered as portal points of interest when that chunk loads
(`NetherFloorOverlayPortalFramePoi`), so travel works both ways under the existing below-zero
rules, exactly as for a stand-alone lit portal. An unlit frame can be lit with flint and steel.

`/netherdepths fortress` lists the frame with each fortress (where, lit or not, obsidian, interior
or portal blocks, pocket, Y limit, band and Deep Dark, and portal registration), and
`/netherdepths portalframe` lists fortress frames after the stand-alone ones.

### Measured on fixed seeds

FreeTerraForged deep preset (floor -256, band -256..-192, lava sea top -224), structures on,
native lava off, every overlay fortress start in a 3072 by 3072 block square around 0,0.

With the route rule (`qa/fortress-portal-route`, QA commit 8d7ef28, run 50660458923, both seeds
passed):

| Seed | Fortresses | Exactly one frame | Landing | Alcove | Lit | Landing places fitting the site rule | of them with a route |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 500500500 | 7 (from 49 placement attempts) | 7/7 | 0 | 7 | 1 | 17 | 0 |
| 20261220 | 27 (from 54 placement attempts) | 27/27 | 0 | 27 | 4 | 31 | 0 |

Every choice agreed with the rule (34/34: an alcove only where no landing place has a route).
The 7 fortresses that used a landing before the route rule (3 and 4 on the two seeds,
`qa/portal-rates` run 50644258197) now use the alcove: none of their fitting landing places can be
walked to from the crossing. On these seeds the crossings stand as bridges in open cavern, with no
floor within a block of the walkway outside it, and the search does not claim a way through the
other pieces, so in practice the alcove is what players find. Walking the generated blocks (all
chunks around the crossing and the frame built) from the walkway to the pocket of the two nearest
alcoves on each seed took 1 step each, with no fluid and no magma on the way.

The earlier run (`qa/portal-rates`, QA commit 43a024a) loaded the nearest fortress's frame chunks,
and the first lit one's, and read the blocks: obsidian 14/14, interior 6/6 (portal blocks on a lit
frame, air on an unlit one), pocket clear 134/134, floor solid 26/26, walkway air beside the alcove
doorway 15/15, and on lit frames 6/6 portal points of interest registered before any reload. Those
frames were alcoves and are unchanged by the route rule: on seed 500500500 the nearest fortress's
frame is a lit alcove at -235, -227..-223, 677..680 (stand at -237, -226, 678); on seed 20261220 it
is an unlit alcove at -187, -230..-226, -322..-319 (stand at -189, -229, -321), and a lit alcove
sits at 481, -224..-220, 933..936 (stand at 479, -223, 934).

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
   the piece count; "Portal frames: 1" with obsidian 14/14, interior air 6/6 (or, lit, portal
   blocks 6/6 and 6/6 registered), pocket clear and floor solid equal to their totals, highest
   write below 0 and clear of Deep Dark; walk to it from the start crossing's walkway without
   jumping more than one block (an alcove is right off the walkway; a landing has a route from it);
   nether bricks above 0; at least one `CastleStalkRoom` with wart and soul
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

- Only fortresses generated after this change get a frame; a fortress whose start was already
  saved keeps its pieces as they were.
- The frame piece is part of the fortress, so its box counts as fortress for the fortress's
  spawn list (blazes can spawn on a landing or in the alcove).

- With native lava on, a neighbour chunk decorated before the fortress reached it cannot rim
  its lava next to the fortress's later air.
- The record of fortress blocks is in memory only. If a neighbour is reloaded from disk
  partway through generation, band features there could reach into the fortress.
- Glowstone's post-load pass can still decorate fortress ceilings, as it can in vanilla.
- Whether FreeTerraForged's biome ids are all vanilla, so that the Overworld biome tag
  matches, has not been checked live.
