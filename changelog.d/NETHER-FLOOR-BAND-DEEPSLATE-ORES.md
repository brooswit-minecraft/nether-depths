bump: minor

### Added
- The Overworld Nether-floor overlay's band now has deposits of the Overworld's deepslate ores in all
  five Nether biomes: coal, copper and iron common, gold, redstone and lapis less so, diamond rare and
  emerald rarest, with Basalt Deltas about twice as rich as the other biomes. The deposits are data
  (`netherdepths:band_ore_*` configured and placed features) and replace only the band's generated
  netherrack, basalt, blackstone and soul soil, through the band's write guard: never bedrock, Deep Dark,
  overlay structures or anything outside the band, and each chunk's veins stay in that chunk so they
  do not depend on generation order. They run after every other band feature in seed slots of their
  own, so Nether gold, quartz, ancient debris and the other features keep their positions. New
  server config `netherFloorOverlayBandOres` (default `true`); set it `false` for a band with only
  the Nether's own ores. Newly generated chunks only; the real Nether, the preset and the Overworld
  outside the band are unchanged.
