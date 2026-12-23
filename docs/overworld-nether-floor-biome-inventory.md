# Nether biome inventory for the overlay band

What the five vanilla Nether biomes have in vanilla Minecraft 1.21.1, and where each thing
stands in the Overworld Nether-floor overlay's band.

**Source.** Vanilla data: the 1.21.1 data files (`data/minecraft/worldgen/biome/*.json`,
`worldgen/configured_carver/nether_cave.json`, `dimension_type/the_nether.json`,
`tags/worldgen/biome/has_structure/*.json`) from the misode `mcmeta` 1.21.1 data export, read
locally. Overlay side: this repository's code and docs at this branch.

**Statuses.**

- **Present**: the overlay does it, in code at this branch.
- **Opt-in**: present but off by default (native lava, `netherFloorOverlayNativeLava`).
- **Missing**: not in the overlay.
- **Verify**: in place through the biome itself, but no runtime check in this work has observed
  it (client-side effects cannot run in CI; spawning was not sampled).
- **By design**: deliberately different, as decided in earlier work.

## Summary

| Group | Rows | Present | Opt-in | Missing | Verify | By design |
| --- | --- | --- | --- | --- | --- | --- |
| Terrain and surface | 6 | 2 | 2 | 0 | 0 | 2 |
| Placed features (biome × feature) | 91 | 76 | 15 | 0 | 0 | 0 |
| Carvers | 1 | 0 | 0 | 1 | 0 | 0 |
| Structures | 4 | 4 | 0 | 0 | 0 | 0 |
| Mob spawns (biome × entry) and spawn costs | 21 | 0 | 5 | 0 | 16 | 0 |
| Ambient effects | 5 | 0 | 0 | 0 | 5 | 0 |
| Dimension rules (not per biome) | 9 | 1 | 0 | 6 | 0 | 2 |
| **Total** | **137** | **83** | **22** | **7** | **21** | **4** |

Four of the "Verify" mob rows (skeletons in soul sand valleys, endermen in three biomes) also
depend on a missing dimension rule, the Nether's monster light rule, noted where they appear.

## Terrain and surface

| Thing | Vanilla | Overlay | Status | Where |
| --- | --- | --- | --- | --- |
| Terrain shape | one `final_density` for all five biomes | a shape per biome; basalt deltas keep the band's earlier shape | Present | `NetherFloorTerrainProfiles`, `overworld-nether-floor-biome-terrain.md` |
| Surface blocks | per-biome Nether surface rule | copy of the vanilla rule, per biome; forest nylium at any height while there is no lava sea (vanilla only above its lava sea) | Present | `NetherFloorNetherSurface`, `overworld-nether-floor-native-surface.md` |
| Floor lava holes | surface rule below Nether Y 32 | with native lava on | Opt-in | `overworld-nether-floor-lava-and-structures.md` |
| Lava sea below Nether Y 32 | noise settings fluid level | with native lava on | Opt-in | same |
| Natural lava pools, wall springs, ceiling falls | (no single vanilla source; stands in for the Nether's visible lava) | own pass, on by default in new worlds (`netherFloorOverlayLavaPools`), basalt deltas richest; not a sea | Present | `NetherFloorBandLava`, `overworld-nether-floor-lava-pools.md` |
| Bedrock roof | Nether roof | none: the band ends at the seam into the Overworld | By design | `overworld-nether-floor-terrain.md` |
| Bedrock floor | Nether floor gradient | the Overworld's own bottom rows are kept | By design | same |

## Placed features

Each biome's vanilla feature list by decoration step, and how the band gets it. "Band pass" is
`NetherFloorBandFeatures` (band-relative, seeded per chunk); lava features are opt-in with native
lava; `ore_quartz_nether` comes from the older quartz pass (`NetherFloorOverlayFeatures`).
Glowstone (`glowstone_extra`, `glowstone`) is placed by the band pass in seed slots of its own.
Glowstone and weeping vines hang only from Nether blocks, and the band's ceiling is mostly the
original Overworld stone kept by the boundary blend, so those features read that stone as
netherrack when they check the block above them.
The lists are copied in `NetherFloorFeatureInventory.VANILLA` and checked by
`NetherFloorFeatureInventoryTest`.

| Biome | Step | Present | Opt-in (lava) |
| --- | --- | --- | --- |
| Nether wastes | 7 underground decoration | `patch_fire`, `patch_soul_fire`, `glowstone_extra`, `glowstone`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_quartz_nether` (quartz pass), `ore_ancient_debris_large`, `ore_debris_small` | `spring_open`, `spring_closed` |
| Nether wastes | 9 vegetal decoration | `brown_mushroom_normal`, `red_mushroom_normal` | `spring_lava` |
| Soul sand valley | 2 local modifications | `basalt_pillar` | |
| Soul sand valley | 7 | `patch_fire`, `patch_soul_fire`, `glowstone_extra`, `glowstone`, `patch_crimson_roots`, `ore_magma`, `ore_soul_sand`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_quartz_nether` (quartz pass), `ore_ancient_debris_large`, `ore_debris_small` | `spring_open`, `spring_closed` |
| Soul sand valley | 9 | | `spring_lava` |
| Basalt deltas | 4 surface structures | `small_basalt_columns`, `large_basalt_columns` | `delta` |
| Basalt deltas | 7 | `basalt_blobs`, `blackstone_blobs`, `patch_fire`, `patch_soul_fire`, `glowstone_extra`, `glowstone`, `brown_mushroom_nether`, `red_mushroom_nether`, `ore_magma`, `ore_gold_deltas`, `ore_quartz_deltas`, `ore_ancient_debris_large`, `ore_debris_small` | `spring_delta`, `spring_closed_double` |
| Crimson forest | 7 | `patch_fire`, `glowstone_extra`, `glowstone`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_quartz_nether` (quartz pass), `ore_ancient_debris_large`, `ore_debris_small` | `spring_open`, `spring_closed` |
| Crimson forest | 9 | `brown_mushroom_normal`, `red_mushroom_normal`, `weeping_vines`, `crimson_fungi`, `crimson_forest_vegetation` | `spring_lava` |
| Warped forest | 7 | `patch_fire`, `patch_soul_fire`, `glowstone_extra`, `glowstone`, `ore_magma`, `ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_quartz_nether` (quartz pass), `ore_ancient_debris_large`, `ore_debris_small` | `spring_open`, `spring_closed` |
| Warped forest | 9 | `brown_mushroom_normal`, `red_mushroom_normal`, `warped_fungi`, `warped_forest_vegetation`, `nether_sprouts`, `twisting_vines` | `spring_lava` |

Counts: Nether wastes 18, soul sand valley 17, basalt deltas 18, crimson forest 18, warped
forest 20, 91 in all; 15 are lava (opt-in), 76 are placed by default.

Runtime check (QA GameTest, seed 500500500, before the fixes on this branch): the band pass
called every listed feature, but vanilla's `ore` feature type (`ore_magma`,
`ore_gravel_nether`, `ore_blackstone`, `ore_gold_nether`, `ore_gold_deltas`,
`ore_quartz_deltas`, `ore_soul_sand`) placed nothing (for example `ore_magma` 0 of 266 chunk
calls), because it reads and writes through section access with the band's Y. That is fixed
on this branch. `brown_mushroom_normal` and `red_mushroom_normal` also place nothing; in the
Nether they grow on top of the bedrock roof (their placement uses the surface heightmap), which
the band does not have, so that matches vanilla's underground.

Crimson and warped fungi, `crimson_forest_vegetation` and `nether_sprouts` also placed nothing
(0 of 16, 0 of 25), because the overlay's copy of the surface rule gave forest floors nylium only
at Nether Y 31 and above. With native lava off the band has no lava sea, so that limit is now
dropped (see the native-surface doc).

After both fixes (QA GameTest, seed 500500500, attempts/placed over the probed chunks):
`ore_magma` 250/76, `ore_blackstone` 234/141, `ore_gold_nether` 234/128, `ore_gravel_nether`
234/110, `ore_soul_sand` 16/5, `crimson_fungi` 16/16, `crimson_forest_vegetation` 16/16,
`warped_fungi` 25/23, `warped_forest_vegetation` 25/23, `nether_sprouts` 25/21,
`twisting_vines` 25/4, `weeping_vines` 16/2, `glowstone` 250/29, `glowstone_extra` 250/6.
`ore_gold_deltas` and `ore_quartz_deltas` placed 0 of 16; both replace only netherrack, and the
probed basalt-delta chunks' band floor is basalt and blackstone, so this is expected but not
confirmed over a larger area.

Before this branch glowstone came from a load-time handler with a few unseeded attempts per
chunk (`NetherFloorGlowstoneHandler`), an approximation rather than vanilla's two placed
features. That handler still serves the `nether_floor_overworld` preset and overlay worlds with
`netherFloorOverlayNativeFeatures` off.

### Beyond vanilla: deepslate ore deposits

Not part of any vanilla Nether biome: the overlay adds deposits of the eight Overworld deepslate
ores to the band (`netherdepths:band_ore_*`, switch `netherFloorOverlayBandOres`, default on),
after every feature above and in seed slots of their own, so the rows above are unchanged. Per
chunk in every biome: coal 8, copper 8, iron 8 veins; gold 3, redstone 3, lapis 2; one diamond
vein and an emerald vein in one chunk of 3. Basalt Deltas add the same again (redstone 4, lapis 3,
diamond 2, emerald 1). See
`overworld-nether-floor-band-ores.md`.

| Biome | Deepslate ore deposits | Status |
| --- | --- | --- |
| Nether wastes | base | Present |
| Soul sand valley | base | Present |
| Basalt deltas | base + Basalt Deltas extra (richest) | Present |
| Crimson forest | base | Present |
| Warped forest | base | Present |

## Carvers

| Thing | Vanilla | Overlay | Status |
| --- | --- | --- | --- |
| `nether_cave` (all five biomes; probability 0.2, y scale 0.5, lava below Nether Y 10) | carves extra tunnels through the Nether's terrain | the Overworld's carvers run with Overworld biomes before the band is carved; no Nether carver runs in the band | Missing |

Not added here: it would have to run after the band carve and before the overlay's structures
are fitted to the carve, and vanilla's Nether carver fills its lowest rows with lava, which
would bypass the native-lava opt-in. A follow-up should place it from the band's own pass with
lava turned into air unless native lava is on.

## Structures

Vanilla biome tags decide which biomes may hold each structure; the overlay's versions read
the same tags against the band's own biome.

| Structure | Vanilla biomes | Overlay | Status | Where |
| --- | --- | --- | --- | --- |
| Nether fortress | all five (`#is_nether`) | overlay fortress, with blaze and wither skeleton spawns | Present | `overworld-nether-floor-overlay-fortress.md` |
| Bastion remnant | crimson forest, Nether wastes, soul sand valley, warped forest | overlay bastion | Present | `overworld-nether-floor-overlay-structures.md` |
| Nether fossil | soul sand valley | overlay fossil | Present | same |
| Ruined portal (Nether) | all five | overlay ruined portal | Present | same |

## Mob spawns

Spawn lists come from the biome at the spawn position. The band's chunks store the real Nether
biomes, so the Overworld's natural spawner reads these lists there. Weights below are vanilla's
(weight, group size). No run in this work counted spawns per biome, so every entry is "Verify".

| Biome | Monsters | Creatures | Spawn costs (budget, charge) |
| --- | --- | --- | --- |
| Nether wastes | ghast 50 (4), zombified piglin 100 (4), magma cube 2 (4), enderman 1 (4), piglin 15 (4) | strider 60 (1–2) | none |
| Soul sand valley | skeleton 20 (5), ghast 50 (4), enderman 1 (4) | strider 60 (1–2) | enderman, ghast, skeleton, strider: 0.15, 0.7 |
| Crimson forest | zombified piglin 1 (2–4), hoglin 9 (3–4), piglin 5 (3–4) | strider 60 (1–2) | none |
| Warped forest | enderman 1 (4) | strider 60 (1–2) | enderman: 0.12, 1.0 |
| Basalt deltas | ghast 40 (1), magma cube 100 (2–5) | strider 60 (1–2) | none |

Rows counted: 14 monster entries (Verify), 5 strider entries (Opt-in: striders spawn on lava,
which the band has only with native lava on), 2 spawn-cost sets (Verify).

Notes:

- Skeletons and endermen use the general monster light check, which takes the dimension's
  rule. The band is in the Overworld, so they need block light 0 there, where the Nether lets
  them spawn up to light 7. That is the "monster light rule" row under dimension rules.
- Ghasts, zombified piglins, piglins, hoglins and magma cubes have their own spawn checks with
  no light test, so the dimension rule does not change them.
- Piglins and hoglins do not zombify in the band (mod rule, see dimension rules).

## Ambient effects

All five are carried by the biome itself, which the client receives with the chunk, so they
should follow the band's biomes. None of them can be checked in CI, which runs no client.

| Effect | Vanilla per biome | Status |
| --- | --- | --- |
| Ambient particles | crimson spores (crimson forest, 0.025), warped spores (warped forest, 0.0143), ash (soul sand valley, 0.0063), white ash (basalt deltas, 0.118), none (Nether wastes) | Verify |
| Ambient loop sound | `ambient.<biome>.loop` for each | Verify |
| Mood and additions sounds | `ambient.<biome>.mood`, `ambient.<biome>.additions` | Verify |
| Music | `music.nether.<biome>` | Verify |
| Fog colour | 0x330808, 0x1b4745, 0x330303, 0x1a051a, 0x685f70 | Verify; the Overworld's renderer also darkens fog colour near the world's bottom, which may mute it in the band |

## Dimension rules

These belong to the Nether dimension (`dimension_type/the_nether.json` and its renderer
effects), not to the biomes. The band is part of the Overworld dimension, so it takes the
Overworld's rules unless the mod changes them.

| Rule | Nether | Band | Status |
| --- | --- | --- | --- |
| Piglin safe (no zombification) | yes | piglins and hoglins do not zombify in the band; zombified ones that enter revert | Present (`NetherFloorZombificationHandler`, `NetherFloorMobConversionHandler`) |
| Monster light rule | spawn at light up to 7, block light limit 15 | Overworld: block light 0 | Missing; left unchanged on purpose by the mob work (PR #16) |
| Thick fog | yes (Nether renderer effects) | Overworld fog | Missing |
| Ultrawarm: water evaporates when placed, ice melts to nothing, wet sponges dry | yes | water and ice behave as in the Overworld | Missing |
| Ultrawarm: lava flows faster and farther | yes | Overworld lava flow | Missing |
| Beds explode, respawn anchors work | yes | beds work, anchors explode | Missing; changes play a lot, needs a decision |
| Ambient light 0.1 | yes | Overworld ambient light 0 | Missing |
| Compasses and clocks spin, fixed time | yes | they work | By design (the band is in the Overworld) |
| Portal coordinate scale 8 | yes | the band's portals follow this mod's portal rules | By design |

## What to do next

Bounded follow-ups, smallest first:

1. Thick fog in the band's Nether biomes (client only, a fog event; needs a client check).
2. The `nether_cave` carver from the band pass, without lava unless native lava is on.
3. Ultrawarm water behaviour in the band (bucket and ice), if wanted.
4. The Nether monster light rule for skeletons and endermen in the band, if wanted (PR #16 kept
   it unchanged on purpose).
5. Bed and respawn anchor behaviour: a play decision, not a parity fix.
