bump: minor

### Added
- The Overworld Nether-floor overlay's band now has natural lava: lava pools set into flat floors,
  lava springs in walls and lava falls from ceilings, with basalt deltas by far the richest (delta
  pools with magma rims). It is not a lava sea and not a terrain change; pools are sealed, springs
  are placed only where their whole flow stays inside the chunk's carved band, and lava keeps clear
  of Deep Dark, bedrock and every structure plus a margin (fortress corridors, portal landings).
  New config `netherFloorOverlayLavaPools`: `NEW_WORLDS` (default: on in worlds created with this
  version, off in older worlds so their new chunks match), `ON`, or `OFF`. The old native lava
  switch keeps its meaning and stays off by default; for a fully lava-free band set both
  `netherFloorOverlayNativeLava = false` and `netherFloorOverlayLavaPools = "OFF"`. Newly generated
  chunks only; the preset and the real Nether are unchanged.
