# Nether Spire

`netherdepths:nether_floor_overlay_spire` is a rare landmark for the Overworld Nether-floor
overlay: a huge, tapering spire of blackstone, basalt and magma that is rooted on the carved
band's floor, runs as one solid body up through the rest of the band and the Overworld rock,
and stands up to 100 blocks above the natural surface. It is the one overlay feature that is
allowed to cross the surface; every other overlay feature stays in the band. The real Nether,
the `nether_floor_overworld` preset and worlds without the overlay never get one.

## Shape

From the bottom up (`NetherFloorSpireShape`):

- a footing of polished basalt and magma that flares about 4 blocks wider over the band's
  first 8 rows;
- a shaft about 20 to 26 blocks across that narrows slightly up to the natural surface;
- above the surface, a concave cone to a single crying obsidian block at the top Y, with an
  obsidian and crying obsidian crown on the last 8 rows.

The outline has 5 to 7 twisting ribs with polished basalt crests, two glowing magma spirals
winding the other way, a band of nether wart blocks or warped wart blocks every 12 rows, and
the odd shroomlight in the grooves. The rest of the shell is polished blackstone bricks with
blackstone, cracked bricks, polished blackstone and a little gilded blackstone; the inside is
solid blackstone. The numbers (radius, rib count, twist, spirals, outline noise) come from the
world seed and the start chunk, so the same seed gives the same spire. No custom block or
asset is used.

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

Starts considered, accepted and rejected (by each reason) are counted since the server
started.

## Building it across chunks

The spire is made of one structure piece per 24 rows, each with a box exactly as wide as its
lowest (widest) row, so the radius never grows inside a box. Vanilla places each piece in each
chunk it overlaps, as that chunk decorates. The piece works out the blocks for that chunk's
columns from the site and seed alone (`StrictMath` trigonometry, so the result is identical
whichever chunk or thread computes it), and writes nothing outside that chunk. The centre
column is part of the spire on every row from the root to the top, so the body is continuous
by construction.

Before the first write, the spire checks its core: the 3x3 columns around the centre, from the
root to the top. If any piece box of another structure touches the core (for example a
mineshaft corridor crossing the centre), the spire is rejected whole and no chunk writes a
single block of it. Every chunk reaches the same answer whichever generates first, because it
reads only the start chunk's structure references and the starts they point to:

- the core lies inside the spire's start chunk, so any structure touching it is referenced
  there;
- the spire is at most 21 blocks wide each side of a centre at chunk offset 8, so every chunk
  it spans is next to the start chunk, and those references are complete and readable from
  each of them during decoration;
- a referenced start more than 7 chunks from the start chunk cannot be read from every spire
  chunk, so it counts as a conflict by itself.

The structure start still exists, so `/locate` can point at a rejected spire;
`/netherdepths spire` says so. Outside generation (a placement command), a chunk that is not
already loaded is never loaded to check: the spire is rejected instead.

Otherwise writes are skipped:

- inside the piece boxes of any other structure that references the chunk (villages,
  mineshafts, strongholds, trial chambers, the overlay fortress and so on), so the spire never
  cuts into them whichever is placed first;
- in a quart cell whose biome is Deep Dark (a backstop: the site check already keeps spires
  away from Deep Dark);
- on bedrock and on any block with a block entity.

Every block the spire writes is recorded per chunk in memory, the same way as the overlay
fortress, so the overlay's later near-seam carve, native lava sea and rims and band features
leave its band rows alone. Surface rules and quartz only change netherrack, so they need no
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
  checks worked out from noise, with either the spire's root, surface and top Y and a teleport
  target, or the reason there is none. Nothing is loaded.
- `/netherdepths spire [radius]` (0 to 12 chunks, default 8) first says whether a spire can
  start in this dimension, then for each spire whose start chunk is loaded: the site; root Y
  against the band's first carved row; the natural surface and top Y against the cap
  `min(surface + 100, max build height - 1)`; a live re-check of the band carve top and surface
  at the centre with the rows spent in the band, in Overworld rock and above the surface; spire
  blocks found against expected in loaded chunks, split into the band, Overworld rock and above
  the surface; and whether the centre column is unbroken from root to top, with its highest
  block and the block above the top. Then the start counts.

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

- A write inside another structure's piece box is skipped, so a village house or a mineshaft
  corridor on the flank can leave a notch or tunnel in the spire. A box across the core rejects
  the whole spire instead, so the body is never cut in two; the cost is that such regions get
  no spire.
- A block entity or bedrock already in the core is left in place, so the centre column can
  show a one-block gap there while the 3x3 core stays joined around it.
- The record of spire blocks is in memory only, like the overlay fortress's. If a neighbour is
  reloaded from disk partway through generation, band features there could reach into the
  spire's band rows.
- Emergence is measured from the generator's surface heights at 9 points; a narrow peak
  between them could rise closer to the top than 32 rows.
- Over an ocean the surface is the water's surface, so the spire rises 100 blocks above the sea.
- Whether FreeTerraForged's biome ids all match the Overworld biome tag has not been checked
  live (the overlay fortress has the same caveat).
