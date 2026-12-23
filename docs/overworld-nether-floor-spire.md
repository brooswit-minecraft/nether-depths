# Nether Spire

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

`netherdepths:nether_floor_overlay_spire` is a rare landmark for the Overworld Nether-floor
overlay: a huge, tapering spire of blackstone, basalt and magma that is rooted on the carved
band's floor, runs as one body up through the rest of the band and the Overworld rock, and
stands up to 100 blocks above the natural surface. Inside it is a hollow dungeon tower: a
doorway at the natural surface and a spiral stair round a central newel through every storey
down into the carved band, walkable both ways with no jumping, mining or flying. Some storeys
below the entrance get a side mini-dungeon of seeded rooms and passages, small high up and
larger with depth, which opens wherever it meets a cave, the band or the open Overworld and
otherwise ends in dead ends. It is the one overlay feature that is
allowed to cross the surface; every other overlay feature stays in the band. The real Nether,
the `nether_floor_overworld` preset and worlds without the overlay never get one.

## Shape

From the bottom up (`NetherFloorSpireShape`):

- a footing of polished basalt and magma that flares about 4 blocks wider over the band's
  first 8 rows;
- a shaft about 20 to 26 blocks across that narrows slightly up to the natural surface;
- above the surface, a cone to a single crying obsidian block at the top Y, with an obsidian
  and crying obsidian crown on the last 8 rows. The tower's cone keeps its width longer than
  the original spire's (taper exponent 0.55 instead of 1.4) so the upper storeys have room,
  and narrows towards the crown.

The outline has 5 to 7 twisting ribs with polished basalt crests, two glowing magma spirals
winding the other way, a band of nether wart blocks or warped wart blocks every 12 rows, and
the odd shroomlight in the grooves. The rest of the shell is polished blackstone bricks with
blackstone, cracked bricks, polished blackstone and a little gilded blackstone. On the tower the
ribs only stand out from the core radius (never cut into it), so the shell is at least 2 blocks
thick round the hollow everywhere. The numbers (radius, rib count, twist, spirals, outline noise) come from the
world seed and the start chunk, so the same seed gives the same spire. No custom block or
asset is used.

## The dungeon tower

Every spire generated now is a hollow tower (`NetherFloorSpireShape` with a
`NetherFloorSpireShape.Tower` layout, planned by `NetherFloorSpireTower`):

- **Storeys.** Floors every 6 rows (a floor and 5 rows of air), anchored on the entrance
  floor, from the lowest floor at or above the root up to the top storey. A storey is part of
  the tower only while the interior radius (the core radius less the outline noise and a
  2-block wall) stays at least 3 over all of its rows, and its ceiling is below the crown. The
  top storey is the last one that fits; everything above its ceiling is solid. On the deep
  preset the top floor ends up 42 to 60 rows above the surface, so roughly half the cone is
  walkable inside.
- **The stair.** A basalt newel runs up the centre column from the root to the tip, with a
  shroomlight on every storey. Round it, in the 8 columns next to it, a spiral stair rises 4
  rows per turn: a polished blackstone brick stair (bottom half, straight) on each side of the
  newel and a polished blackstone landing on each corner. Every tread has exactly 3 rows of air
  above it, and each storey floor is flush with one landing, so every storey has a way up and a
  way down. A one-block walkway runs round the stair on every floor.
- **Side rooms (optional).** Storeys at least 5 blocks wide get four rooms: diagonal walls
  out from 3 blocks, a wall ring 3 blocks out with a 3-wide doorway on each axis, and on
  storeys at least 8.5 wide a second ring 6 blocks out with a 2-wide gap at a seeded place.
  They never stand on the stair, the walkway round it, the entrance corridor or a dungeon's spur, so
  they are always branches off the route, never in its way. Floors have shroomlights 4 blocks
  out on the axes; storeys above the surface have a 1x2 window on one axis, turning each storey.
- **Surface entrance.** For each side, the natural ground 2 blocks past the shell's widest
  point near the surface (8 rows below the centre's surface) is a candidate floor. The side
  whose ground is nearest the centre's surface wins (over water only when every side is
  water). A 3-wide corridor with 3 clear rows runs level from the walkway through the shell to
  that apron column, so the doorway opens straight onto the ground outside.
- **Side dungeons (optional).** About 30% of the storeys below the entrance (never the one
  just above the lowest) get a seeded mini-dungeon (`NetherFloorSpireTower`): a 3-wide spur out
  of the storey's walkway through the shell, then a chain of 3-wide passages (3 rows of air) and
  rectangular rooms (4 rows of air), each one leaving the room before it from a seeded side.
  - *Size with depth.* With depth `d` from 0 at the entrance to 1 at the lowest storey, a
    dungeon tries for `1 + floor(4d)` rooms (plus 0 or 1, at most 6), rooms `3 + floor(4d)`
    blocks a side (plus 0 or 1, at most 7) and passages `2 + floor(4d)` long (plus 0 to 2, at
    most 8). Nothing reaches more than `shell + 6 + 22d` blocks from the centre, and never more
    than 40. Over 40 seeded towers in the unit tests the shallow quarter averaged 1.7 rooms,
    79 floor blocks and a reach of 20.6; the deep quarter 4.3 rooms, 287 floor blocks and 33.9.
  - *Fitting.* Rooms and passages keep a block of wall between each other (only a passage and
    the room it leaves share one) and never cross back into the shell. A room or passage is left
    out, and the dungeon simply ends there, where the planner's noise read says it would stand in
    the lava sea, in water that reaches the surface, in the rows the overlay carves after
    structures (the near-seam slice under the band's top), so a late carve never runs into a
    dungeon wall, or where the Overworld's own noise puts a fluid (an aquifer's lava or water)
    in the space the room or passage would carve, read every row on every other column. So a
    dungeon is never planned through a fluid pocket, which the piece would have to seal and
    which would cut off the rooms beyond it: it ends before the pocket instead.
  - *Built from rock, never into air.* Inside the shell the dungeon follows the tower's rules.
    Outside it, the piece only replaces solid terrain: it carves air where the room needs space
    and lays polished blackstone floors, blackstone and brick walls and a blackstone ceiling
    with a shroomlight in each room, but it never writes a block where the world already has
    air (or a plant or other replaceable block). A natural fluid is never drained into the
    dungeon: where the dungeon wants air (only a pocket the planner's samples missed), the fluid
    is sealed with blackstone, and floors, walls
    and ceilings replace it, so no fluid stands in or next to the dungeon's carved air. So
    where a room or passage meets a natural cave, the band's open air or the open Overworld,
    that gap stays open as a way in and out. Dead ends are fine; no bottom exit is needed.
  - The storey's side-room walls open along the spur, so every room is reachable from the
    storey on foot. A tower with no dungeon is still built, and a dungeon near Deep Dark is
    left out.

No spawners, chests or loot are added.

## Where and how often

Placement `netherdepths:nether_floor_spire_region` (`NetherFloorSpirePlacement`) splits the
world into square regions of `netherFloorOverlaySpireRegionChunks` chunks (default 64, so
1024 blocks). Each region has exactly one candidate chunk and one roll, both worked out from
the world seed, the region's coordinates and the structure set's fixed salt (`1630487213`,
in `structure_set/nether_floor_overlay_spire.json`). The candidate is only tried when the roll
is below `netherFloorOverlaySpireChance` (default 0.2). Candidates stay a quarter of a region
away from the region's far edges, so two spires are never close together. A candidate that
fails a check below means no spire in that region: no other chunk of the region is ever tried.

The site is the centre of the candidate chunk. It gets a spire only when all of these hold;
every check reads noise only, so no chunk is loaded:

1. The overlay is registered and on for this dimension, the generator is not the preset's,
   and `netherFloorOverlaySpire` is on (default true). This is the same gate as the overlay
   fortress, so the real Nether, the preset and an overlay-off world never get a spire.
2. The natural surface at the site (the generator's own `WORLD_SURFACE_WG` height, minus one
   for the top block itself; over water that is the water's surface) is at least 8 rows above
   the band's top.
3. The top Y is `min(surface Y + 100, max build height - 1)`, using the dimension's own
   `getMaxBuildHeight()`, which is exclusive. At least 32 rows of spire must stand above the
   highest natural surface sampled at the centre and at 8 points around the spire's footprint
   at surface level. Otherwise there is no spire (for example a mountain near the build limit).
4. The root is the band's first carved row (`firstCarvedY`, worked out from the dimension's
   own min Y, never a fixed -64). Every column of the root's footprint must be carved by the
   overlay at least 16 rows above that row, with the carve top computed exactly as the terrain
   computes it, so the spire is really standing in the band.
5. No quart cell that is Deep Dark lies under, in, or within the Deep Dark blend radius (two
   cells) of the spire's underground part, from the band's first carved row up to the surface.
6. A surface entrance fits: some side has ground just outside the shell on which a climbable
   storey can be anchored (rejection `NO_ENTRANCE`).
7. No Deep Dark cell is under, in or next to the underground part of the entrance corridor.

Side dungeons are never a reason to reject a site: a room that does not fit is left out.

Starts considered, accepted and rejected (by each reason) are counted since the server
started.

## Building it across chunks

The spire is made of one structure piece per 24 rows, each with a box exactly as wide as its
lowest (widest) row, so the radius never grows inside a box, plus one piece for each corridor and each side dungeon (dungeons reach at most 3 chunks from
the start chunk).
A block two boxes share is written only by the first box that holds it, so nothing is written
twice. Vanilla places each piece in each
chunk it overlaps, as that chunk decorates. The piece works out the blocks for that chunk's
columns from the site and seed alone (`StrictMath` trigonometry, so the result is identical
whichever chunk or thread computes it), and writes nothing outside that chunk, air included
for the hollow. The layout (`Tower`: the entrance and the dungeons' rooms and passages) is planned once when the structure starts and
saved with each piece, so every chunk builds from the same numbers. The centre column is part
of the spire on every row from the root to the top, so the body is continuous by construction.

Before the first write, the spire checks its protected boxes: the 5x5 columns around the
centre (newel, stair and walkway) from the root to the top, and the entrance corridor. If any
piece box of another structure touches them (for example a mineshaft corridor crossing the
centre), the spire is rejected whole and no chunk writes a
single block of it, so the route is never cut. Every chunk reaches the same answer whichever
generates first, because it reads only the structure references of the chunks the protected
boxes overlap and the starts they point to:

- the core lies inside the spire's start chunk and the corridors reach at most 23 blocks from
  a centre at chunk offset 8, so every protected box lies in the start chunk or a chunk next to
  it, and any structure touching one is referenced in a chunk it overlaps;
- the shell is at most 21 blocks wide each side, so every chunk the spire spans is next to the
  start chunk. While any of them decorates, the start chunk is at least carved, so every chunk
  next to it already has its complete references. A corridor chunk can be two chunks from the
  chunk decorating, where a world-gen region serves chunks only at their structure-starts
  status, so the references are read at that status;
- a decorating chunk reads starts up to 8 chunks away, so a referenced start more than 7 chunks
  from the start chunk (8 less how far the tower's own pieces reach, which is 1) cannot be read
  from every tower chunk, and it counts as a conflict by itself;
- the side dungeons reach up to 3 chunks from the start chunk, so a start that is read can still
  be out of reach of a dungeon on the far side (7 east of the start chunk is 10 from a dungeon
  chunk 3 west). Such a dungeon is left out whole, spur and doorway included, and the rest of the
  spire is built: which dungeons stay depends only on where the referenced starts are, which every
  chunk reads the same, so no chunk builds part of a dungeon. A unit test generates chunk by chunk
  in both orders with a start on the far side and checks the tower and the other dungeons come
  out whole and nothing of the left-out dungeon is built.

The structure start still exists, so `/locate` can point at a rejected spire;
`/netherdepths spire` says so. Outside generation (a placement command), a chunk that is not
already loaded is never loaded to check: the spire is rejected instead.

Otherwise writes are skipped:

- inside the piece boxes of any other structure that references the chunk (villages,
  mineshafts, strongholds, trial chambers, the overlay fortress and so on), so the spire never
  cuts into them whichever is placed first;
- in a quart cell whose biome is Deep Dark (a backstop: the site check already keeps spires
  away from Deep Dark);
- on bedrock, and on any block with a block entity outside the protected boxes (inside them,
  where the route runs, a block entity a feature left, such as a monster room's chest or
  spawner, is replaced so it cannot block the route; a structure there rejects the spire).

Every block the spire writes is recorded per chunk in memory, the same way as the overlay
fortress, so the overlay's later near-seam carve, native lava sea and rims and band features
leave its band rows alone, including the air of the hollow, the stairs and the dungeons. Side dungeons are not
protected boxes: another structure across a dungeon only notches it, the way it notches the
shell's flank, and the tower is still built. (A tower saved by the first tower build, with its
one lower exit, keeps that exit protected.)
Surface rules and quartz only change netherrack, so they need no
guard. The spire's step is `surface_structures`; Overworld springs and ores do not replace its
blocks.

## Config

In `netherdepths-overlay-server.toml`:

| Key | Default | Meaning |
| --- | --- | --- |
| `netherFloorOverlaySpire` | `true` | Spires can start in the overlay. |
| `netherFloorOverlaySpireRegionChunks` | `64` | Side of a region in chunks (4 to 1024). |
| `netherFloorOverlaySpireChance` | `0.2` | Chance a region's candidate is tried. |
| `netherFloorOverlaySpireTestEveryRegion` | `false` | Testing: every region's roll passes. |

All of them only affect chunks generated after a change. Changing the region size moves the
candidates for chunks generated afterwards, so only change it on a fresh test world.

## Read-only commands

Both need permission level 2 and write nothing.

- `/netherdepths spire candidates [regions]` (0 to 3, default 1) lists the regions around you:
  each region's candidate site, its roll and whether it passes, and for passing rolls the site
  checks worked out from noise, with either the spire's root, surface and top Y, a teleport
  target at the entrance and the number of side dungeons and rooms, or the
  reason there is none. Nothing is
  loaded.
- `/netherdepths spire [radius]` (0 to 12 chunks, default 8) first says whether a spire can
  start in this dimension, then for each spire whose start chunk is loaded: the site; root Y
  against the band's first carved row; the natural surface and top Y against the cap
  `min(surface + 100, max build height - 1)`; a live re-check of the band carve top and surface
  at the centre with the rows spent in the band, in Overworld rock and above the surface; spire
  blocks found against expected in loaded chunks, split into the band, Overworld rock and above
  the surface (air of the hollow included), with dungeon blocks outside the tower counted on
  their own line together with the natural openings left as air and the fluid sealed; the protected-box check; for the tower its layout
  (entrance side, floor and apron end; for each dungeon its side, storey, rooms and passages,
  floor area, reach and first room; storeys and the top storey's radius) and a walk of the
  route on the world's actual blocks (`NetherFloorSpireRoute`): entrance down to the lowest
  storey and back, entrance up to the top floor, the fewest clear rows over a step, every
  storey's way up and down, and whether every dungeon room is reachable from its storey; and whether the centre
  column is unbroken from root to top, with its highest block and the block above the top. A
  spire saved before the tower existed has no layout and is reported as the original solid
  spire. Then the start counts.

## Walking the route (the rule the checks use)

A player can stand on a full block or a bottom stair with 3 rows of air above it. A step goes
to the next standing place north, south, east or west, at most one row up or down, when the
walking surfaces where the two meet differ by at most half a block (a stair's surface is its
top on its back half and half a block lower on its front half). That is what a player walks
without jumping (vanilla steps up 0.6 blocks), and the same step walks back. The unit tests and
the command use the same walker; the tests run it on the shape's own blocks for many seeds.

## Checking it on a fresh world

Builds and live checks are for the reviewer and JW; none of this was run in this change. Use a
fresh disposable world for each run and never an existing save.

Candidate sites and rolls for a seed are pure arithmetic, so these are known without a game
(eligibility still depends on the terrain, which only the game can tell). Seed `500500500`:

- Defaults (region 64, chance 0.2): the regions around spawn whose roll passes are region
  -1,0 at block x -616 z 584 (roll 0.040), region 1,1 at x 1256 z 1144 (roll 0.052) and region
  -1,-2 at x -840 z -1384 (roll 0.127). The other 13 regions in x and z -2..1 fail their roll.
- Test override (`netherFloorOverlaySpireTestEveryRegion = true`, region 16): every region is
  tried; the candidates nearest spawn are x 120 z 168, x 104 z -136, x -232 z 8, x 280 z 168
  and x -200 z -232.

Procedure:

1. Before creating the world, set in the config: overlay on for `minecraft:overworld`,
   `netherFloorOverlaySpireTestEveryRegion = true` and `netherFloorOverlaySpireRegionChunks = 16`.
   Native lava at its default (off). Create a fresh FreeTerraForged world, seed `500500500`.
2. Run `/netherdepths spire candidates 2`. Pick a line marked `SPIRE` and teleport to it, or
   run `/locate structure netherdepths:nether_floor_overlay_spire` and go there.
3. Let the chunks around it load, then run `/netherdepths spire 4` at the spire.
4. Evidence to collect:
   - **Root depth:** root Y equals the band's first carved row (5 rows above the world's min
     Y), and the live line shows rows in the band greater than 16. Go down into the band next to
     the spire and look at the basalt and magma footing on the band floor.
   - **Walkable tower:** the "Route on the world's blocks" line says walkable, with no storey
     missing a way up or down and at least 3 clear rows over every step. Then walk it: from the
     entrance's teleport target in through the doorway, down the spiral stair to the lowest
     storey, and back up the same way; then up to the top storey. Walk into a deep side
     dungeon's rooms and back, and out through any opening where it meets a cave. No jump, no
     block broken or placed.
   - **Continuous body:** "Core check ... clear", "unbroken from root to top", and found equal
     to expected in all three zones (any shortfall should match another structure's box, which
     the spire skips on its flanks).
   - **Overlap cases (measured blocks, not the shape):** with every region rolling, some spires
     meet mineshafts or other structures. For one whose core check names another structure,
     blocks found must be 0 in all three zones and the centre column must have no spire rows:
     nothing was written. For one with a shortfall but a clear core check, the centre column
     must still read "unbroken from root to top"; stand in the other structure's corridor to
     see the notch.
   - **Emergence:** above-surface blocks found greater than 0, and a screenshot from the
     ground showing the spire coming out of the terrain.
   - **Height cap:** top Y equal to the cap, the highest centre block equal to the top Y, and
     air above it. For a capped case, a site on high terrain should show top Y equal to max
     build height - 1 (319 in a standard Overworld).
5. Defaults: on a second fresh world with the default config, `/netherdepths spire candidates 2`
   should mostly show failing rolls (about one region in five passes); `/locate` still finds a
   spire, just further away.
6. Control: a fresh FreeTerraForged world with the same seed and the overlay off.
   `/netherdepths spire` must say a spire cannot start here, and `/locate structure
   netherdepths:nether_floor_overlay_spire` must find none.
7. Control: the real Nether in any of these worlds. `/netherdepths spire` there must say a
   spire cannot start here, and `/locate` must find none (the structure set only matches
   Overworld biomes, and the gate refuses anything but the overlay).

## Known limits

- The tower is climbable only while a storey is at least 3 blocks wide inside; the cone above
  the top storey (roughly its upper 40 to 60 rows on a 100-row spire) is solid.
- Dungeons are planned from noise (the Nether density in the band, the Overworld's own
  height in the rock above), which does not see Overworld carvers or caves. The piece reads the
  world's real blocks, so a cave there just becomes an opening; the planner only uses noise to
  stay out of the lava sea, sea water and the late-carved seam rows.
- An opening can leave a dungeon floor block missing over a cave, so a room can have a hole in
  its floor. Walls and ceilings missing where a cave was are openings by design.
- Another structure can notch a dungeon.
- Vanilla vegetation (trees, leaves) and snow can grow onto the entrance apron outside the
  doorway after the spire is placed.
- The hollow is dark away from the newel and floor shroomlights, so Overworld mobs can spawn in
  the side rooms. A monster room that generated in the shell's flank outside the protected
  boxes keeps its spawner and chest.
- Over water the entrance opens at the water's surface.
- Pieces saved before this change (no `Tower` data) still build the original solid spire.

- A write inside another structure's piece box is skipped, so a village house or a mineshaft
  corridor on the flank can leave a notch or tunnel in the spire. A box across the core rejects
  the whole spire instead, so the body is never cut in two; the cost is that such regions get
  no spire.
- Bedrock already in the core is left in place (bedrock only sits on the band's floor rows,
  below the first carved row, so this does not reach the route).
- The record of spire blocks is in memory only, like the overlay fortress's. If a neighbour is
  reloaded from disk partway through generation, band features there could reach into the
  spire's band rows.
- Emergence is measured from the generator's surface heights at 9 points; a narrow peak
  between them could rise closer to the top than 32 rows.
- Over an ocean the surface is the water's surface, so the spire rises 100 blocks above the sea.
- Whether FreeTerraForged's biome ids all match the Overworld biome tag has not been checked
  live (the overlay fortress has the same caveat).
