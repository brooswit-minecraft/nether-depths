# Deepslate ore deposits in the Overworld overlay's band

The overlay's carved band gets deposits of the Overworld's deepslate ores in all five Nether
biomes, so a trip into the band pays out. Basalt Deltas are the richest. The Nether's own ores
(Nether gold, quartz, ancient debris) are kept exactly as they were.

## What is placed

Per chunk, as veins × vein size (OreFeature `size`):

| Ore | All five biomes | Extra in Basalt Deltas |
| --- | --- | --- |
| `deepslate_coal_ore` | 8 × 17 | 8 × 17 |
| `deepslate_copper_ore` | 8 × 10 | 8 × 10 |
| `deepslate_iron_ore` | 8 × 9 | 8 × 9 |
| `deepslate_gold_ore` | 3 × 9 | 3 × 9 |
| `deepslate_redstone_ore` | 3 × 8 | 4 × 8 |
| `deepslate_lapis_ore` | 2 × 7 | 2 × 7 |
| `deepslate_diamond_ore` | 1 × 6 in one chunk of 2 | 1 × 6 every chunk |
| `deepslate_emerald_ore` | 1 × 3 in one chunk of 6 | 1 × 3 in one chunk of 3 |

So Basalt Deltas hold about twice as much in all, and three times the diamonds and emeralds.
The size is how many blocks a vein tries; it places fewer where the band is open or the block
is not stone the deposit may replace. Veins are spread evenly over the band's height (band
Y 0 to its top, the same band-relative anchors as the Nether's own features), and each vein's
biome is the biome at its own position.

## Where they may go

- Only into the band's generated Nether stone: netherrack, basalt and blackstone (block tag
  `netherdepths:band_ore_replaceable`). Never bedrock, deepslate, sculk, stone, soul sand or soul
  soil, air, lava or water, structure blocks, or the Nether's own ores.
- Every block goes through the band's write guard, the same one as every other band feature
  (see `overworld-nether-floor-native-features.md`): at or above the floor rows, below that
  column's carve top, never in a preserved Deep Dark cell, and never into a block an overlay
  structure (fortress, bastion remnant, Nether fossil, ruined portal, portal frame) wrote.
- Only into the chunk being decorated. A vein that would cross a chunk border is cut there. So a
  chunk's deposits never depend on which neighbour generated first.
- In basalt deltas the floor is basalt and blackstone, so ore shows on the floor there as well
  as in walls.

## How it runs

The deposits are data in the mod: configured features
`data/netherdepths/worldgen/configured_feature/band_ore_<ore>.json` and placed features
`data/netherdepths/worldgen/placed_feature/band_ore_<ore>.json` (all five biomes) and
`band_ore_<ore>_basalt_deltas.json`. The biome check is the placement modifier
`netherdepths:band_biome`, since vanilla's `minecraft:biome` filter only accepts features listed
in the biome itself. `NetherFloorBandOres` holds the same table, checked against the files by
`NetherFloorBandOresTest`.

`NetherFloorBandFeatures` runs them once per chunk, after every other band feature, with feature
seeds from slot 2000 of decoration step 6 (no Nether biome has a feature there). Since they run
last and in seeds of their own, every other band feature, the quartz pass and glowstone land
exactly where they did before. A data pack that removes one of the placed features turns just
that deposit off; the others keep their seeds.

## Turning it off

Server config `netherFloorOverlayBandOres` in `netherdepths-overlay-server.toml`, default `true`:

```toml
netherFloorOverlayBandOres = false
```

Off gives a band with only the Nether's own ores, identical to before this change. Like every
overlay setting it only affects chunks generated after the change, never existing ones. The
deposits do not depend on `netherFloorOverlayNativeFeatures`. The real Nether, the
`nether_floor_overworld` preset and the Overworld outside the band never get them.

`/netherdepths features` (permission 2) counts the eight deepslate ores per biome in loaded
chunks below the seam, next to the Nether's own feature blocks. Overworld ores left in original
stone between a column's carve top and the seam also count there.
