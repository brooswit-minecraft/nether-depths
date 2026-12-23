# Natural lava pools and springs in the overlay band

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

The band now has natural lava of its own: lava pools set into its floors, lava springs in its walls
and lava falls from its ceilings, with basalt deltas by far the richest. This is a separate pass
from native lava (`netherFloorOverlayNativeLava`), which still means the Nether's lava sea and
vanilla's own springs and delta features and stays **off** by default.

It is not a lava sea and not a terrain change: the band's density, floors and ceilings are exactly
as before, and the pass only swaps a few floor and wall blocks for lava (and, in basalt deltas, some
pool rims for magma).

## What generates

Per chunk, after every band feature has run (`NetherFloorBandLava`, rules in
`NetherFloorLavaPools`). An attempt only counts where its own position's biome allows it
(attempt *i* places only if *i* is below that biome's rate), so a chunk that straddles two biomes
gets each biome's share.

| Biome | Pool attempts | Largest pool radius | Dip filled up to | Two-deep middle | Magma rim | Wall springs | Ceiling falls |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Basalt deltas | 32 | 4 | 3 blocks | 60% | 70% of rim blocks | 12 | 8 |
| Nether wastes | 3 | 3 | 2 blocks | 40% | none | 3 | 1 |
| Soul sand valley | 1 | 2 | 2 blocks | 25% | none | 2 | 1 |
| Crimson forest | 1 | 2 | 2 blocks | 25% | none | 2 | 1 |
| Warped forest | 1 | 2 | 2 blocks | 25% | none | 2 | 1 |

These are attempts: many fail because a pool needs a sealed basin and a spring needs a wall whose
whole flow stays in the chunk, so the real counts are lower (see the QA numbers in the PR). A pool
attempt tries up to three floors of its column; springs and falls look in the middle 8x8 blocks of
the chunk, where their flow has room.

- **Pools**: a rounded disc with a level lava surface one block below the floor at its centre. Floor
  substrate at that level becomes lava (two deep in the middle when rolled), and shallow dips below
  it fill with lava to their solid bottom, so pools also form on the rough floors of basalt deltas.
  Bumps above the surface stay as they are. Every lava block has a solid block or more pool lava on
  every side and below and open band air above; columns that would leave lava open are dropped
  until the basin is sealed. In basalt deltas the rim turns partly to magma, like vanilla's delta
  pools. Pools never flow.
- **Wall springs**: one lava source in a wall with exactly one open side. It pours out, falls to the
  floor and spreads, as in the Nether.
- **Ceiling falls**: one lava source in a ceiling with air below: a lava fall to the floor.

## Where it may and may not go

- Every block the pass writes is in the chunk being decorated and goes through the band write guard
  (`NetherFloorBandFeatures.allowed`): inside the carved band, never the floor rows (bedrock), never
  Deep Dark, never a block an overlay structure wrote. Only generated band substrate is replaced:
  netherrack, basalt, blackstone, soul sand, soul soil, crimson and warped nylium, gravel and magma.
  Ores (including Nether gold, quartz and ancient debris), glowstone, fossils and structure blocks are
  never replaced.
- Lava stays 3 quart cells (12 blocks) away from any Deep Dark cell, past its boundary blend.
- Every structure piece referenced by the chunk or its neighbours is protected with a margin of 6
  blocks sideways and 4 up and down: no lava, no pool rim and no spring flow may enter it. This
  covers overlay fortress corridors and their openings, bastions, fossils, ruined portals and the
  portal frames' landing pockets, and any other structure, generically. If a referenced structure
  start cannot be read from the generation region, the chunk gets no lava at all.
- A spring is placed only after a simulation of vanilla's lava flow outside the Nether (lava drops
  2 levels per block; a falling column lands and spreads 7, 5, 3, 1; lava that can fall does not
  spread) shows that every block its lava can reach is inside the chunk, inside the carved band
  (so never into an Overworld cave above the band), clear of Deep Dark and of every structure
  margin, and touches no water. The simulation is a superset of the real flow, so the real flow
  is always smaller.

## Settling, determinism and cost

- Every lava block placed gets one fluid tick in its own chunk, as vanilla's own spring feature
  and the exposed-fluid fix do. The tick runs only once the chunk is ticking, through the normal
  fluid rules: a spring starts to flow, and a sealed pool stays as it is. Nothing flows during
  generation, and no chunk is loaded or force-loaded.
- Attempts use their own feature seeds (decoration step 1, slots 2000 and up), so every other band
  feature, glowstone included, lands exactly where it did before.
- Nothing outside the chunk is read for a decision except biomes and structure references, which
  are final long before decoration, so the result does not depend on chunk generation order.
- Later features of a neighbouring chunk can still place blocks next to a pool or a spring's flow;
  the pass does not reserve space for them.

## The switch: `netherFloorOverlayLavaPools`

In `netherdepths-overlay-server.toml` (per world, `serverconfig/`):

| Value | Effect |
| --- | --- |
| `"NEW_WORLDS"` (default) | On in worlds created with this version or later; off in worlds that existed before it |
| `"ON"` | On in every world, older ones included (new chunks only) |
| `"OFF"` | No lava from this pass |

Why `NEW_WORLDS`: NeoForge writes the default of a key that is missing from an existing world's
server config the next time the world loads. A plain on-by-default switch would therefore turn the
pass on in every existing world, and that world's new chunks would suddenly differ from its old
ones. Instead, a brand-new world gets a small marker (a NeoForge level attachment on the Overworld,
`netherdepths:nether_floor_lava_pools_world`) when it first loads, before any chunk generates, and
`NEW_WORLDS` only runs the pass where that marker is. A world that existed before this version is
already initialised when it loads, gets no marker, and nothing is written into it. The tradeoff: an
existing world that wants the pools must say `"ON"`, and a world copied into a fresh save folder
without its `data/` files counts as old.

### Fully lava-free band (compatibility and QA)

Native lava keeps its meaning and stays off by default. To keep a band with no lava at all, as
before this change, the server config (or `defaultconfigs/netherdepths-overlay-server.toml` for new
worlds, which is what the QA workflows write) needs both lines:

```toml
netherFloorOverlayNativeLava = false
netherFloorOverlayLavaPools = "OFF"
```

A QA workflow that writes only `netherFloorOverlayNativeLava = false` creates a new world, so it
gets the pools by default; add the second line to keep it lava-free.

`/netherdepths features` reports the setting, whether the pass is on in this world, and pools,
pool lava, magma rim blocks, wall springs and ceiling falls per biome since the server started.

## Not covered yet

- The Spire (#13 and #21) is in another PR stack. It is protected here only through its structure
  pieces' bounding boxes plus the margin. When the stacks meet, its exit corridor and landing boxes
  should be structure pieces (or added to the clearance list in `NetherFloorBandLava.clearances`)
  so the corridor out of the tower and the landing stay dry even where they extend past the tower's
  own pieces.
- Lava flows as in the Overworld (ultrawarm lava is listed as missing in the biome inventory).
- Striders spawn on lava; whether they appear on the new pools depends on the band's spawn rules
  (mob spawn parity is a separate PR).
