# Native Nether features in the Overworld overlay

The overlay's carved band now gets the five Nether biomes' own vanilla placed features,
read from each biome's vanilla generation settings, so warped forests have warped fungi and
twisting vines, basalt deltas have basalt columns, and so on.

## Inventory

Every feature in the vanilla 1.21.1 biome files is accounted for once
(`NetherFloorFeatureInventory`, checked by `NetherFloorFeatureInventoryTest`).

| Biome | Placed by the band pass | Handled elsewhere |
| --- | --- | --- |
| Nether wastes | `patch_fire`, `patch_soul_fire`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal` | `spring_open` (lava work), `glowstone_extra` (existing glowstone pass), `glowstone` (existing glowstone pass), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Soul sand valley | `basalt_pillar`, `patch_fire`, `patch_soul_fire`, `patch_crimson_roots`, `ore_magma`, `ore_soul_sand`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small` | `spring_open` (lava work), `glowstone_extra` (existing glowstone pass), `glowstone` (existing glowstone pass), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Basalt deltas | `small_basalt_columns`, `large_basalt_columns`, `basalt_blobs`, `blackstone_blobs`, `patch_fire`, `patch_soul_fire`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gold_deltas`, `ore_quartz_deltas`, `ore_ancient_debris_large`, `ore_debris_small` | `delta` (lava work), `spring_delta` (lava work), `glowstone_extra` (existing glowstone pass), `glowstone` (existing glowstone pass), `spring_closed_double` (lava work) |
| Crimson forest | `patch_fire`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal`, `weeping_vines`, `crimson_fungi`, `crimson_forest_vegetation` | `spring_open` (lava work), `glowstone_extra` (existing glowstone pass), `glowstone` (existing glowstone pass), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |
| Warped forest | `patch_fire`, `patch_soul_fire`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_ancient_debris_large`, `ore_debris_small`, `brown_mushroom_normal`, `red_mushroom_normal`, `warped_fungi`, `warped_forest_vegetation`, `nether_sprouts`, `twisting_vines` | `spring_open` (lava work), `glowstone_extra` (existing glowstone pass), `glowstone` (existing glowstone pass), `spring_closed` (lava work), `ore_quartz_nether` (existing quartz pass), `spring_lava` (lava work) |

Characteristic features (the ones that make each biome recognisable, all placed here):

- **Nether wastes:** Nether mushrooms, fire patches, magma, Nether gold ore.
- **Soul sand valley:** basalt pillars, soul fire patches, soul sand blobs, crimson roots.
- **Basalt deltas:** small and large basalt columns, basalt and blackstone blobs.
- **Crimson forest:** crimson fungi (with huge fungi), weeping vines, crimson roots and fungus.
- **Warped forest:** warped fungi (with huge fungi), twisting vines, Nether sprouts, warped roots and fungus.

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

- Only carved blocks: at or above the floor rows (bedrock stays), below that column's carve top.
- Never a preserved Deep Dark cell, and never anything above the band.
- The decorated chunk, or a direct neighbour that has already finished its own decoration
  (so its carve and surface are final). A neighbour still waiting loses that part of the
  feature, so a fungus at a chunk edge can occasionally be cut. Nothing further away.
- In a neighbour, the limit is that chunk's own smoothed carve top, recorded on the chunk
  when its carve finished (not saved with the chunk). Between the smoothed carve top and
  the raw seam the terrain is original Overworld, so writes there are refused. A
  neighbour with no recorded carve top, for example one reloaded from disk, refuses
  every write.
- No chunk is loaded or created for this. Work per chunk is one pass over the features of
  the biomes present, like vanilla's own decoration.
- Runs once per chunk at decoration time, after the carve and the surface blocks.
- Config: `netherFloorOverlayNativeFeatures` (default `true`), newly generated chunks only.

## Proof on a fresh disposable world

Never on an existing save. With the overlay enabled:

1. Explore the band until loaded chunks include each Nether biome.
2. Run `/netherdepths features 6` (permission 2, read-only, loaded chunks only). It prints, per
   biome, counts of blocks that only features make (stems, shroomlight, vines, sprouts, roots,
   fungi, fire, mushrooms, magma, gold ore, debris) plus basalt, blackstone and soul sand, and
   how many times each band feature was tried and placed since start.
3. Expected: crimson_stem and weeping vines in crimson forests, warped_stem, twisting vines and
   sprouts in warped forests, basalt in basalt deltas well above the surface count, soul fire in
   soul sand valleys, mushrooms and fire in Nether wastes, and a non-zero placed count for every
   characteristic feature listed above.
4. Repeat in a second fresh world with `netherFloorOverlayNativeFeatures = false`: those
   feature-only blocks should be gone (glowstone and quartz remain, from their own passes).
