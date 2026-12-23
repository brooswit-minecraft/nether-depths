# Deepslate ore deposits in the Overworld overlay's band

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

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
| `deepslate_lapis_ore` | 2 × 7 | 3 × 7 |
| `deepslate_diamond_ore` | 1 × 10 | 2 × 10 |
| `deepslate_emerald_ore` | 1 × 6 in one chunk of 3 | 1 × 6 |

So Basalt Deltas hold about twice as much in all, three times the diamonds and four times the
emeralds. The size is how many blocks a vein tries; it places far fewer, because the band is
mostly open and a vein only replaces the stone listed below. Small veins suffer most, so the
diamond and emerald veins are bigger than vanilla's and fewer. Veins are spread evenly over the band's height (band
Y 0 to its top, the same band-relative anchors as the Nether's own features), and each vein's
biome is the biome at its own position.

## Where they may go

- Only into the band's generated Nether stone: netherrack, basalt, blackstone and soul soil (block
  tag `netherdepths:band_ore_replaceable`; soul soil is most of a soul sand valley's solid ground in
  the band). Never bedrock, deepslate, sculk, stone, soul sand, air, lava or water, structure
  blocks, or the Nether's own ores.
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

## Runtime check

QA GameTest (branch `qa/band-ores`, not for merge, run 50654275186): FreeTerraForged deep preset,
seed 500500500, band y -256..-192, native lava off, two fresh worlds that differ only in
`netherFloorOverlayBandOres`. In the same 45 chunks (3×3 around one interior example of each
biome), deepslate ores in carved band blocks went from 0 to: Basalt Deltas 604 (diamond 9),
warped forest 322, Nether wastes 208, crimson forest 148, soul sand valley 86. Nether gold,
quartz and ancient debris counts were identical in both worlds, and so were the Overworld's own
deepslate ores in Deep Dark, in the floor rows and above the band.

## Checking it in game

On a fresh disposable world only (never an existing save), with the overlay on and the same
seed twice, once with `netherFloorOverlayBandOres = false` and once with the default:

1. Go to the same spot in each world's band, for example a Basalt Deltas floor.
2. Run `/netherdepths features 4` in both. The deepslate ore rows for that biome are 0 with the
   switch off and present with it on; the Nether gold, quartz and debris rows are about the same.
3. Look at the walls and floor: deepslate ores sit in netherrack, basalt, blackstone and soul soil,
   never in deepslate, sculk, bedrock or structure blocks.
