# Native Nether features in the Overworld overlay

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

The overlay's carved band now gets the five Nether biomes' own vanilla placed features,
read from each biome's vanilla generation settings, so warped forests have warped fungi and
twisting vines, basalt deltas have basalt columns, and so on.

## Inventory

Every feature in the vanilla 1.21.1 biome files is accounted for once
(`NetherFloorFeatureInventory`, checked by `NetherFloorFeatureInventoryTest`).

| Biome | Placed by the band pass | Handled elsewhere |
| --- | --- | --- |
| Nether wastes | `patch_fire`, `patch_soul_fire`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal` | `spring_open` (lava work), `glowstone_extra` (band pass, glowstone slots), `glowstone` (band pass, glowstone slots), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Soul sand valley | `basalt_pillar`, `patch_fire`, `patch_soul_fire`, `patch_crimson_roots`, `ore_magma`, `ore_soul_sand`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small` | `spring_open` (lava work), `glowstone_extra` (band pass, glowstone slots), `glowstone` (band pass, glowstone slots), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Basalt deltas | `small_basalt_columns`, `large_basalt_columns`, `basalt_blobs`, `blackstone_blobs`, `patch_fire`, `patch_soul_fire`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gold_deltas`, `ore_quartz_deltas`, `ore_ancient_debris_large`, `ore_debris_small` | `delta` (lava work), `spring_delta` (lava work), `glowstone_extra` (band pass, glowstone slots), `glowstone` (band pass, glowstone slots), `spring_closed_double` (lava work) |
| Crimson forest | `patch_fire`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal`, `weeping_vines`, `crimson_fungi`, `crimson_forest_vegetation` | `spring_open` (lava work), `glowstone_extra` (band pass, glowstone slots), `glowstone` (band pass, glowstone slots), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Warped forest | `patch_fire`, `patch_soul_fire`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal`, `warped_fungi`, `warped_forest_vegetation`, `nether_sprouts`, `twisting_vines` | `spring_open` (lava work), `glowstone_extra` (band pass, glowstone slots), `glowstone` (band pass, glowstone slots), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |

Characteristic features (the ones that make each biome recognisable, all placed here):

- **Nether wastes:** Nether mushrooms, fire patches, magma, Nether gold ore.
- **Soul sand valley:** basalt pillars, soul fire patches, soul sand blobs, crimson roots.
- **Basalt deltas:** small and large basalt columns, basalt and blackstone blobs.
- **Crimson forest:** crimson fungi (with huge fungi), weeping vines, crimson roots and fungus.
- **Warped forest:** warped fungi (with huge fungi), twisting vines, Nether sprouts, warped roots and fungus.

Glowstone (`glowstone_extra`, `glowstone`) is placed by the band pass too, band-relative and
seeded like every other feature, but after the other features of its decoration step and in
feature-seed slots of its own (1000 and 1001), so adding it moved no other feature. It used to
come from a separate load-time handler with its own unseeded attempts; that handler now only
runs for the `nether_floor_overworld` preset, for worlds using this mod's biome source, and for
overlay worlds with `netherFloorOverlayNativeFeatures` off. Chunks it had already marked as
owed glowstone are still finished.

Glowstone stays in the chunk being decorated: its writes outside that chunk are refused, and
glowstone in another chunk reads as cave air while it grows. Vanilla's cluster adds a block only
next to exactly one glowstone block, so a neighbour's cluster seen across the border would change
it, and which neighbour generates first would change the result. With this, a chunk's glowstone is
the same whatever order its neighbours generate in. The cost is that a cluster that would cross a
chunk border is cut straight there; vanilla's clusters can cross. Neighbours' other features can
write into a chunk only after it has finished its decoration, and none of them replaces
glowstone, so they do not change this.

Ceiling features (`glowstone_extra`, `glowstone`, `weeping_vines`) only start under a Nether
block: netherrack, basalt or blackstone for glowstone, netherrack or nether wart block for the
vines. Where the band is open up to the seam, its ceiling is the original Overworld stone that
the boundary blend keeps, so these three features see `#minecraft:base_stone_overworld` blocks
(stone, deepslate, tuff and the like) as netherrack when they look up. Only that read changes:
they still write only into carved blocks, never Deep Dark, never above the carve top.

Lava is kept apart on purpose: lava springs (`spring_open`, `spring_closed`,
`spring_closed_double`, `spring_delta`, `spring_lava`) and the basalt deltas' lava pools
(`delta`) are not decorations, so they are not placed here. They belong to the separate
lava work, as do the surface rule's floor lava holes. Structures (fortresses, bastions,
fossils, ruined portals) are separate too.

## Band-relative placement

Features see the band as their whole world: Y 0 is the band's lower bound, the top is the
band's top, and heightmaps are capped there like the Nether's roof caps them. So vanilla's
height ranges, `above_bottom`/`below_top` anchors and every-layer counts land inside the
band, on the same "Nether Y" the carve and the surface blocks use. Absolute anchors (ancient
debris at Nether Y 8 to 24, for example) keep their Nether meaning. Biome filters see the real
biome at each position, so a feature only places where its biome is.

## What a feature may change

- Deposits, rock blobs, lava and terrain stay at or above the floor rows (bedrock stays), below
  that column's carve top.
- Discrete vegetation (including huge fungi) and basalt columns/pillars may extend above the
  band only when their actual configured-feature attempt is rooted in the carved band. Candidate
  positions and biome filters still use the original band-relative placement pipeline. Only
  replaceable material above the carve can be changed; ordinary Overworld rock is not excavated.
  World build height, Deep Dark and recorded structure writes remain protected.
- The decorated chunk, or a direct neighbour that has already finished its own decoration
  (so its carve and surface are final). A neighbour still waiting loses that part of the
  feature, so a fungus at a chunk edge can occasionally be cut. Nothing further away.
- In a neighbour, the limit is that chunk's own smoothed carve top, recorded on the chunk
  when its carve finished (not saved with the chunk). Between the smoothed carve top and
  the raw seam the terrain is original Overworld, so only qualified rooted growth may extend
  into replaceable material there. A
  neighbour with no recorded carve top, for example one reloaded from disk, refuses
  every write.
- Vanilla's `ore` feature (magma, gravel, blackstone, Nether gold, deltas gold and quartz,
  soul sand) writes straight into chunk sections rather than through `setBlock`, but it asks
  `ensureCanWrite` for every block first, and the band answers that with the same guard. So
  each ore block keeps to carved blocks, below the column's carve top, out of Deep Dark and
  fortresses, and out of neighbours that are not finished, even when the vein started in an
  allowed place. Section access needs the band to start on a section boundary (it does with
  the default lower bound, the world's min Y); otherwise these ores are skipped. Before this
  was handled, every `ore` feature placed nothing in the band.
- No chunk is loaded or created for this. Work per chunk is one pass over the features of
  the biomes present, like vanilla's own decoration.
- Runs once per chunk at decoration time, after the carve and the surface blocks.
- Config: `netherFloorOverlayNativeFeatures` (default `true`), newly generated chunks only.

## Deepslate ore deposits

After every vanilla feature, the band pass also places the overlay's own deepslate ore deposits
(coal to emerald, richest in Basalt Deltas) through the same guard, kept to the decorated chunk.
They have their own switch, `netherFloorOverlayBandOres` (default `true`), and do not move any
feature listed here. See `overworld-nether-floor-band-ores.md`.

## Proof on a fresh disposable world

Never on an existing save. Run two fresh disposable worlds with the same seed, the overlay on,
and native surfaces on in both (`netherFloorOverlayNativeSurface = true`, the default). The only
setting that differs is `netherFloorOverlayNativeFeatures`: on in world ON, off in world OFF.

`/netherdepths features [radius]` (permission 2, read-only, loaded chunks only) prints, per
biome, counts of blocks that only features make (stems, shroomlight, vines, sprouts, roots,
fungi, fire, mushrooms, magma, gold ore, debris) plus basalt, blackstone and soul sand. Use it
to find where each biome is and which blocks to look at. Its placement and write totals are for
the whole game process, so they also count every other world opened since launch. Do not use
them for acceptance; if you keep them, read them in a fresh process or as the change between
two readings.

Acceptance, per biome:

1. In world ON, find a spot in the biome's band and write down its coordinates.
2. Load the identical coordinates in world OFF.
3. At those coordinates, the biome's feature blocks are present in world ON and absent in world
   OFF, while the surface blocks match in both:
   - crimson forest: crimson stems or crimson fungi, weeping vines;
   - warped forest: warped stems or warped fungi, twisting vines, nether sprouts;
   - basalt deltas: basalt columns and blackstone blobs standing above the surface;
   - soul sand valley: soul fire, basalt pillars;
   - Nether wastes: brown or red mushrooms, fire.
4. A biome that was not visited in both worlds is untested, not passed.

Quartz comes from its own pass and appears in both worlds. Glowstone appears in both too: in
world ON from the band pass at generation, in world OFF from the load-time handler, so its
positions differ between the two.

### Cross-chunk guard

Check two cases separately in world ON:

- **Interior:** a fungus whose whole tree stands inside one chunk is complete. This is the
  positive case.
- **Border:** a fungus at a chunk edge, where the neighbour had not finished decorating or was
  reloaded from disk, may be cut off at the edge. That is allowed. What must hold is that
  the neighbour's uncarved Overworld blocks and its preserved Deep Dark blocks next to the
  fungus are unchanged: compare them with the same coordinates in world OFF.
