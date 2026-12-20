# Native Nether surface blocks in the Overworld overlay

The overlay used to leave every carved block as plain netherrack. With this change the
carved Nether band gets the same surface blocks the real Nether uses, per biome, from a
copy of the vanilla 1.21.1 Nether surface rule (`worldgen/noise_settings/nether.json`).

## What each biome gets

| Biome | Floors | Ceilings |
| --- | --- | --- |
| Basalt deltas | basalt or blackstone (state selector noise), gravel patches near Nether Y 30–34 | basalt |
| Soul sand valley | soul sand or soul soil (state selector noise), gravel patches near Nether Y 30–34 | soul sand or soul soil |
| Crimson forest | crimson nylium on floor tops, nether wart block where the wart noise is high | netherrack |
| Warped forest | warped nylium on floor tops, warped wart block where the wart noise is high | netherrack |
| Nether wastes | soul sand and gravel strips near Nether Y 30–34, netherrack elsewhere | netherrack |

Crimson and warped nylium: vanilla puts it only on floors at Nether Y 31 and above, because
everything lower in the Nether is its lava sea. The band has no lava sea unless native lava is
on, and its floors sit far below Nether Y 31, so with native lava off (the default) the forests
get nylium and wart blocks on floor tops at any height, with vanilla's noise conditions (the
netherrack patches stay). With native lava on, vanilla's height limit applies as before. The
`nether_floor_overworld` preset's own surface rule drops that limit for the same reason. Without
nylium, crimson and warped fungi, roots and sprouts have nothing to grow on.

"Nether Y" is the height inside the overlay band (`y - bandLowerY`, rounded), the same
coordinate the carve already samples the Nether density at. So the 30–34 strips sit where
they sit in the real Nether: just above its lava sea level.

## How it is applied

- Once per chunk, at decoration time, right after the near-seam carve, when the whole
  carved column is final (`NetherFloorNetherSurface`).
- Only netherrack inside the carved range (`firstCarvedY` up to the smoothed carve top) is
  changed, and only where the block's biome is one of the five Nether biomes.
- Untouched: preserved Deep Dark cells, original blocks kept by the boundary blend, the
  bottom floor rows (bedrock gradient), everything above the carve top, and the real Nether.
- Stone depth above and below each block is counted the way vanilla's surface system counts
  it. Fluids do not count as stone; air resets the count.
- Noises (`surface`, `patch`, `nether_state_selector`, `netherrack`, `nether_wart`,
  `soul_sand_layer`, `gravel_layer`) and the surface positional random come from the overlay's
  Nether random state, so the result follows the world seed.
- Config: `netherFloorOverlayNativeSurface` (default `true`) in
  `netherdepths-overlay-server.toml`. It only affects chunks generated after the change.
  Set it `false` on a disposable world to compare with plain netherrack.

## Left out on purpose

- **Bedrock floor and roof rules.** The overlay keeps the Overworld's own bedrock and
  bottom rows; the Nether's bedrock roof would make no sense mid-world.
- **Floor lava holes** (`surface_depth <= 0` below Nether Y 32, which vanilla fills with
  lava). These are not decorations and are not placed here. They are counted
  (`NetherFloorNetherSurface.lavaHolesSkipped()`) for the separate lava accounting.
- **Features** (fungi, roots, basalt columns, blackstone blobs, soul fire, and so on) come
  from the separate placed-feature work, not from the surface rule.

## Checking it

On a fresh disposable world (never an existing save), with the overlay enabled:

1. Generate around a crimson or warped forest pocket in the band and look for nylium floors.
2. Find a soul sand valley pocket: floors and ceilings should be soul sand and soul soil.
3. Find a basalt deltas pocket: basalt ceilings, basalt and blackstone floors.
4. Repeat with `netherFloorOverlayNativeSurface = false` in a second fresh world: all plain
   netherrack.

`NetherFloorSurfaceRulesTest` checks the rule copy for each biome without booting the game.
